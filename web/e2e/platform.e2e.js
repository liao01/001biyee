import { randomBytes } from 'node:crypto'
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { test, expect } from '@playwright/test'
import { approvePublication, loadDemo, login, reviewerToken, tripTitle } from './demo.js'

const demo = loadDemo()
const mailDir = process.env.E2E_MAIL_CAPTURE_DIR
// 与 scripts/e2e_dify_stub.py 的固定输出一致。
const PLANNED_SUGGESTION = '演示建议：夜间散步'
const TRAVELOGUE_PREFIX = '演示游记：'

// 读取本机邮件捕获目录中发给该邮箱的最新验证链接，只取路径与查询串，按当前前端地址打开。
const verificationPath = async (email) => {
  let link
  await expect.poll(() => {
    const mails = readdirSync(mailDir).filter((name) => name.endsWith('.json'))
      .map((name) => { try { return JSON.parse(readFileSync(join(mailDir, name), 'utf8')) } catch { return null } })
      .filter((mail) => mail?.email === email && mail.kind === 'VERIFY_EMAIL')
    link = mails.at(-1)?.link
    return Boolean(link)
  }, { message: `verification mail for ${email}`, timeout: 15_000 }).toBe(true)
  const url = new URL(link)
  return url.pathname.replace(/^\/travel/, '') + url.search
}

test.describe('关键旅程：邮箱认证', () => {
  test.skip(!mailDir, '需要由 scripts/run_browser_e2e.py 提供的邮件捕获目录')

  test('新用户在浏览器中注册，经邮件链接验证后登录，刷新后会话保持', async ({ page }) => {
    const email = `e2e-${demo.label}-signup-${randomBytes(3).toString('hex')}@example.test`
    // 口令规则：至少 10 个字符并同时包含字母和数字。
    const password = `Demo7${randomBytes(8).toString('hex')}`

    await page.goto('/CardList')
    await page.waitForFunction(() => typeof window.showLogin === 'function')
    await page.evaluate(() => window.showLogin())
    const dialog = page.getByRole('dialog')
    await dialog.getByText('去注册').click()
    await dialog.getByLabel('邮箱').fill(email)
    await dialog.getByLabel('密码', { exact: true }).fill(password)
    await dialog.getByLabel('确认密码').fill(password)
    await dialog.getByRole('button', { name: '注册并发送验证邮件' }).click()
    await expect(dialog.getByRole('status').filter({ hasText: '请检查邮箱' })).toBeVisible()

    await page.keyboard.press('Escape')
    await page.goto(await verificationPath(email))
    await expect(page.getByRole('heading', { level: 1, name: '验证邮箱' })).toBeVisible()
    await expect(page.getByRole('status').filter({ hasText: '邮箱验证成功' })).toBeVisible()

    await login(page, { email, password })
    await page.goto('/itineraries')
    await expect(page.getByRole('heading', { level: 1, name: '我的行程' })).toBeVisible()
    await expect(page.getByRole('heading', { name: '还没有行程' })).toBeVisible()
    await page.reload()
    await expect(page.getByRole('heading', { level: 1, name: '我的行程' })).toBeVisible()
  })

  test('注册后直接粘贴一次性码也能验证，登录后可以退出', async ({ page }) => {
    const email = `e2e-${demo.label}-code-${randomBytes(3).toString('hex')}@example.test`
    const password = `Demo7${randomBytes(8).toString('hex')}`

    await page.goto('/CardList')
    await page.waitForFunction(() => typeof window.showLogin === 'function')
    await page.evaluate(() => window.showLogin())
    const dialog = page.getByRole('dialog')
    await dialog.getByRole('button', { name: '去注册' }).click()
    await dialog.getByLabel('邮箱').fill(email)
    await dialog.getByLabel('密码', { exact: true }).fill(password)
    await dialog.getByLabel('确认密码').fill(password)
    await dialog.getByRole('button', { name: '注册并发送验证邮件' }).click()
    await dialog.getByRole('link', { name: '粘贴验证码' }).click()

    const code = new URL(await verificationPath(email), 'http://localhost').searchParams.get('token')
    await page.getByLabel('邮件中的验证码或链接').fill(code)
    await page.getByRole('button', { name: '验证邮箱' }).click()
    await expect(page.getByRole('status').filter({ hasText: '邮箱验证成功' })).toBeVisible()
    await page.getByRole('link', { name: '返回发现页并登录' }).click()
    await expect(page).toHaveURL(/CardList/)

    await login(page, { email, password })
    await page.getByRole('button', { name: '打开账户菜单' }).click()
    await page.getByRole('menuitem', { name: '退出登录' }).click()
    await expect(page.getByRole('button', { name: '登录', exact: true })).toBeVisible()
  })
})

test.describe('关键旅程：AI 规划与 AI 游记（本机 Dify 替身）', () => {
  test('负责人保存规划需求、生成建议并确认后，建议写入行程', async ({ page }) => {
    await login(page, demo.accounts.owner)
    await page.goto(`/itineraries/${demo.itineraries.planned}`)
    await expect(page.getByRole('heading', { level: 1, name: tripTitle(demo, 'planned') })).toBeVisible()
    await page.getByRole('button', { name: '打开 AI 行程规划' }).click()

    const panel = page.getByRole('complementary', { name: 'AI 行程规划' })
    await panel.getByLabel('总预算').fill('3000')
    await panel.getByLabel('人文').check()
    await panel.getByRole('button', { name: '保存 AI 规划需求' }).click()
    await expect(panel.getByRole('button', { name: '生成 AI 行程建议' })).toBeEnabled()
    await panel.getByRole('button', { name: '生成 AI 行程建议' }).click()

    const diff = panel.getByRole('region', { name: '检查建议差异' })
    await expect(diff.getByText(PLANNED_SUGGESTION).first()).toBeVisible()
    // 建议在确认前不改变行程。
    await expect(page.locator('.itinerary-days').getByText(PLANNED_SUGGESTION)).toHaveCount(0)
    await diff.getByRole('button', { name: '选择全部建议', exact: true }).click()
    await panel.getByRole('button', { name: '确认并写入行程' }).click()

    await expect(page.locator('.itinerary-days').getByText(PLANNED_SUGGESTION).first()).toBeVisible()
    await page.reload()
    await expect(page.locator('.itinerary-days').getByText(PLANNED_SUGGESTION).first()).toBeVisible()
  })

  test('已完成行程的负责人选择实际到访生成游记草稿并提交发布', async ({ page }) => {
    await login(page, demo.accounts.owner)
    await page.goto(`/itineraries/${demo.itineraries.completed}`)
    await page.getByRole('button', { name: 'AI 游记' }).click()
    const travelogue = page.getByRole('region', { name: 'AI 游记' })

    await travelogue.getByLabel(/拙政园/).first().check()
    await travelogue.getByLabel('可公开的描述').first().fill('演示数据：园林安静，适合慢慢走。')
    await travelogue.getByRole('button', { name: '生成草稿' }).click()

    const draft = travelogue.getByRole('button', { name: new RegExp(`^${TRAVELOGUE_PREFIX}`) }).first()
    await expect(draft).toBeVisible()
    await draft.click()
    await expect(travelogue.getByLabel('标题')).toHaveValue(new RegExp(`^${TRAVELOGUE_PREFIX}`))
    await expect(travelogue.getByLabel('正文')).toHaveValue(/园林安静/)

    await travelogue.getByLabel('社区分类').selectOption({ index: 1 })
    await travelogue.getByLabel('我已检查内容，同意公开发布').check()
    await travelogue.getByRole('button', { name: '确认发布' }).click()
    // 本机没有配置内容安全服务，游记进入人工审核，审核通过前不公开。
    await expect(travelogue.getByRole('status').filter({ hasText: '已提交人工审核' })).toBeVisible()
  })
})

test.describe.serial('关键旅程：公开复制与推荐', () => {
  test.skip(!reviewerToken, '需要由 scripts/run_browser_e2e.py 签发的一次性管理员令牌')
  test.skip(!demo.publication.pendingReview, '本批演示数据的公开行程已通过审核')

  test.beforeAll(async () => {
    await approvePublication(reviewerToken, demo.publication.publicId, '演示数据：公开复制与推荐旅程')
  })

  test('审核通过后，同行者把公开行程复制为自己的独立草稿', async ({ page }) => {
    const title = tripTitle(demo, 'completed')
    await login(page, demo.accounts.companion)
    await page.goto(`/public-itineraries/${demo.publication.publicId}`)
    await expect(page.getByRole('heading', { level: 1, name: title })).toBeVisible()
    await page.getByRole('button', { name: '复制为独立草稿' }).click()

    await expect(page).toHaveURL(/\/itineraries\/\d+$/)
    expect(page.url()).not.toContain(`/itineraries/${demo.itineraries.completed}`)
    await expect(page.getByRole('heading', { level: 1 })).toContainText('苏州')

    // 副本属于同行者自己，出现在“我的行程”里，而不是共享分组。
    await page.goto('/itineraries')
    await expect(page.getByRole('heading', { name: '还没有行程' })).toHaveCount(0)
  })

  test('同行者在“为你推荐”中按偏好看到公开内容和推荐理由', async ({ page }) => {
    await login(page, demo.accounts.companion)
    await page.goto('/CardList')
    await page.getByRole('button', { name: '为你推荐' }).click()
    const panel = page.getByRole('region', { name: '为你推荐' })
    await panel.getByLabel('目的地类型或名称').fill('苏州')
    await panel.getByRole('button', { name: '保存偏好并更新推荐' }).click()

    const results = panel.getByRole('region', { name: '推荐结果' })
    const item = results.locator('article').filter({ hasText: '苏州' }).first()
    await expect(item).toBeVisible()
    await expect(item.locator('p').last()).not.toBeEmpty()
  })
})
