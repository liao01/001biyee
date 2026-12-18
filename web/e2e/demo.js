import { randomUUID } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { expect, request as playwrightRequest } from '@playwright/test'

// 读取演示数据生成器的结果文件；文件位于被 Git 忽略的 .demo/ 中，口令不进入仓库。
export const loadDemo = () => {
  const file = process.env.E2E_DEMO_FILE
  if (!file) throw new Error('Set E2E_DEMO_FILE to the result file written by scripts/seed_demo_data.py')
  return JSON.parse(readFileSync(file, 'utf8'))
}

export const tripTitle = (demo, key) => {
  const city = { in_progress: '杭州进行中', completed: '苏州已完成', planned: '成都计划', governance: '厦门治理' }[key]
  return `演示-${demo.label}-${city}`
}

export const login = async (page, account) => {
  await page.goto('/CardList')
  await page.waitForFunction(() => typeof window.showLogin === 'function')
  await page.evaluate(() => window.showLogin())
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('邮箱').fill(account.email)
  await dialog.getByLabel('密码').fill(account.password)
  await dialog.getByRole('button', { name: '登录' }).click()
  await expect(dialog).toBeHidden()
}

// 管理端登录需要图片验证码，旅程中的管理员操作通过管理端 API 完成；
// 令牌由 scripts/run_browser_e2e.py 为一次性环境签发，并只经环境变量传入。
export const apiUrl = process.env.E2E_API_URL || 'http://127.0.0.1:8080'
export const reviewerToken = process.env.E2E_ADMIN_TOKEN
export const appealReviewerToken = process.env.E2E_APPEAL_REVIEWER_TOKEN

export const adminApi = token => playwrightRequest.newContext({ baseURL: apiUrl, extraHTTPHeaders: { token } })

export const expectOk = async (response, label) => {
  expect(response.status(), label).toBeLessThan(300)
  return response.status() === 204 ? null : response.json()
}

export const approvePublication = async (token, publicId, reason) => expectOk(await (await adminApi(token)).post(
  `/lyw/admin/moderation/cases/${publicId}/decisions`,
  { data: { commandId: randomUUID(), action: 'APPROVE', reason } }), 'approve publication')
