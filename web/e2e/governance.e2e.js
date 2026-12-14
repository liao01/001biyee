import { randomUUID } from 'node:crypto'
import { test, expect, request as playwrightRequest } from '@playwright/test'
import { loadDemo, login, tripTitle } from './demo.js'

const demo = loadDemo()
const apiUrl = process.env.E2E_API_URL || 'http://127.0.0.1:8080'
const reviewerToken = process.env.E2E_ADMIN_TOKEN
const appealReviewerToken = process.env.E2E_APPEAL_REVIEWER_TOKEN

// 管理端登录需要图片验证码，旅程中的管理员操作通过管理端 API 完成；
// 令牌由 scripts/run_browser_e2e.py 为一次性环境签发，并只经环境变量传入。
const adminApi = token => playwrightRequest.newContext({ baseURL: apiUrl, extraHTTPHeaders: { token } })

const expectOk = async (response, label) => {
  expect(response.status(), label).toBeLessThan(300)
  return response.status() === 204 ? null : response.json()
}

const openRequest = async (api, title, appeal) => {
  const body = await expectOk(await api.get('/lyw/admin/governance/requests?closed=false'), 'governance queue')
  const item = body.content.find(entry => entry.title === title && entry.appeal === appeal)
  expect(item, `${appeal ? 'appeal' : 'report'} for ${title} in the queue`).toBeTruthy()
  return item
}

const resolve = async (api, item, outcome, reason) => expectOk(await api.post(
  `/lyw/admin/governance/requests/${item.id}/resolution`,
  { data: { commandId: randomUUID(), outcome, reason } }), `resolve ${outcome}`)

test.describe('关键旅程：举报与申诉', () => {
  test.skip(!reviewerToken || !appealReviewerToken, '需要由 scripts/run_browser_e2e.py 签发的一次性管理员令牌')
  test.skip(!demo.governance?.pendingReview, '本批演示数据的治理行程没有进入人工审核')

  test('同行者举报公开行程，删除后作者申诉，另一名管理员复核恢复', async ({ browser, page }) => {
    const title = tripTitle(demo, 'governance')
    const publicPath = `/public-itineraries/${demo.governance.publicId}`
    const reviewer = await adminApi(reviewerToken)
    const appealReviewer = await adminApi(appealReviewerToken)

    // 1. 审核通过后公开可见。
    await expectOk(await reviewer.post(`/lyw/admin/moderation/cases/${demo.governance.publicId}/decisions`, {
      data: { commandId: randomUUID(), action: 'APPROVE', reason: '演示数据：审核通过' } }), 'approve publication')
    await page.goto(publicPath)
    await expect(page.getByText(title)).toBeVisible()

    // 2. 同行者在公开页举报。
    await login(page, demo.accounts.companion)
    await page.goto(publicPath)
    await page.getByRole('button', { name: '举报' }).click()
    await page.getByLabel('举报理由').fill('演示数据：怀疑包含广告信息')
    await page.getByRole('button', { name: '提交举报' }).click()
    await expect(page.getByRole('status').filter({ hasText: '已提交举报' })).toBeVisible()

    // 3. 管理员处理举报并删除公开版本；匿名访客看不到内容。
    await resolve(reviewer, await openRequest(reviewer, title, false), 'DELETE', '演示数据：核实后删除公开版本')
    const visitor = await browser.newPage()
    await visitor.goto(publicPath)
    await expect(visitor.getByRole('heading', { level: 1, name: '公开行程' })).toBeVisible()
    await expect(visitor.getByText(title)).toHaveCount(0)

    // 4. 举报人收到处理结果。
    await page.goto('/notices')
    await expect(page.getByText(`删除 · ${title}`)).toBeVisible()

    // 5. 作者在通知中看到处置并申诉。
    const author = await browser.newPage()
    await login(author, demo.accounts.owner)
    await author.goto('/notices')
    const notice = author.locator('article').filter({ hasText: `删除 · ${title}` })
    await expect(notice).toBeVisible()
    await notice.getByRole('button', { name: '申诉' }).click()
    await notice.getByLabel('申诉理由').fill('演示数据：内容为真实游记，没有广告')
    await notice.getByRole('button', { name: '提交申诉' }).click()
    await expect(author.getByRole('status').filter({ hasText: '已提交申诉' })).toBeVisible()

    // 6. 原处置人不能复核自己的决定；由另一名管理员撤销原决定。
    const appeal = await openRequest(reviewer, title, true)
    const evidence = await expectOk(await reviewer.get(`/lyw/admin/governance/requests/${appeal.id}`), 'appeal evidence')
    expect(evidence.content.options).toEqual([])
    await resolve(appealReviewer, appeal, 'OVERTURN', '演示数据：复核后撤销删除')

    // 7. 作者和举报人都收到复核结果，公开页恢复展示。
    await author.goto('/notices')
    await expect(author.getByText(`撤销原决定 · ${title}`)).toBeVisible()
    await page.goto('/notices')
    await expect(page.getByText(`处置经申诉撤销 · ${title}`)).toBeVisible()
    await visitor.goto(publicPath)
    await expect(visitor.getByText(title)).toBeVisible()

    await reviewer.dispose()
    await appealReviewer.dispose()
  })
})
