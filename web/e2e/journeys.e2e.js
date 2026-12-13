import { test, expect } from '@playwright/test'
import { loadDemo, login, tripTitle } from './demo.js'

const demo = loadDemo()

test.describe('关键旅程：演示数据', () => {
  test('负责人在我的行程中看到进行中、已完成和计划中的行程', async ({ page }) => {
    await login(page, demo.accounts.owner)
    await page.goto('/itineraries')
    await expect(page.getByRole('heading', { level: 1, name: '我的行程' })).toBeVisible()
    for (const key of ['in_progress', 'completed', 'planned']) {
      await expect(page.getByRole('heading', { name: tripTitle(demo, key) })).toBeVisible()
    }
  })

  test('进行中的行程展示实际到访、共同费用和协作成员', async ({ page }) => {
    await login(page, demo.accounts.owner)
    await page.goto(`/itineraries/${demo.itineraries.in_progress}`)
    await expect(page.getByRole('heading', { level: 1, name: tripTitle(demo, 'in_progress') })).toBeVisible()

    await page.getByRole('button', { name: '旅行执行' }).click()
    const execution = page.getByRole('region', { name: '旅行执行' })
    await expect(execution.getByRole('heading', { name: '实际到访', exact: true })).toBeVisible()
    await expect(execution.getByText('西湖').first()).toBeVisible()

    await page.getByRole('button', { name: '预算与费用' }).click()
    const expenses = page.getByRole('region', { name: '预算与费用' })
    await expect(expenses.getByText('演示数据：两晚酒店')).toBeVisible()

    await page.getByRole('button', { name: '行程协作' }).click()
    const collaboration = page.getByRole('complementary', { name: '行程协作' })
    await expect(collaboration.getByRole('heading', { name: '协作成员' })).toBeVisible()
  })

  test('已完成的行程可以比较计划与实际并进入游记生成', async ({ page }) => {
    await login(page, demo.accounts.owner)
    await page.goto(`/itineraries/${demo.itineraries.completed}`)
    await page.getByRole('button', { name: '旅行执行' }).click()
    const execution = page.getByRole('region', { name: '旅行执行' })
    await expect(execution.getByRole('heading', { name: '计划路线' })).toBeVisible()
    await expect(execution.getByRole('heading', { name: '实际路线' })).toBeVisible()
    await expect(execution.getByText('拙政园').first()).toBeVisible()
    // 只打开游记面板选择到访记录，不触发 AI 生成，因此不依赖 Dify。
    await page.getByRole('button', { name: 'AI 游记' }).click()
    const travelogue = page.getByRole('region', { name: 'AI 游记' })
    await expect(travelogue.getByRole('heading', { name: '选择实际到访' })).toBeVisible()
    await expect(travelogue.getByText('拙政园').first()).toBeVisible()
  })

  test('受邀成员可以通过链接打开共享的进行中行程，但打不开负责人的其他行程', async ({ page }) => {
    // 当前“我的行程”列表只列出自己负责的行程；协作者通过邀请或通知链接进入共享行程。
    await login(page, demo.accounts.companion)
    await page.goto(`/itineraries/${demo.itineraries.in_progress}`)
    await expect(page.getByRole('heading', { level: 1, name: tripTitle(demo, 'in_progress') })).toBeVisible()
    await page.goto(`/itineraries/${demo.itineraries.planned}`)
    await expect(page.getByRole('heading', { level: 1, name: tripTitle(demo, 'planned') })).toHaveCount(0)
  })

  test('待审核的公开行程不会对匿名访客展示', async ({ page }) => {
    test.skip(!demo.publication.pendingReview, '本批演示数据的公开行程已通过审核')
    await page.goto(`/public-itineraries/${demo.publication.publicId}`)
    await expect(page.getByRole('heading', { level: 1, name: '公开行程' })).toBeVisible()
    await expect(page.getByText(tripTitle(demo, 'completed'))).toHaveCount(0)
  })
})
