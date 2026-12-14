import { readFileSync } from 'node:fs'
import { expect } from '@playwright/test'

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
