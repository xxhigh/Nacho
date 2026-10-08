import { expect, test } from '@playwright/test'

const subjects = ['언어이해', '자료해석', '창의수리', '언어추리', '수열추리']

test.beforeEach(async ({ page }) => {
  await page.route('**/api/auth/me', route => route.fulfill({ json: {
    id: '00000000-0000-0000-0000-000000000100',
    email: 'learner@example.com', displayName: '학습자', avatarUrl: null, admin: false,
  } }))
  await page.route('**/api/auth/configuration', route => route.fulfill({ json: { googleEnabled: true } }))
  await page.route('**/api/exams', route => route.fulfill({ json: [] }))
})

test('사이드바의 풀이 Tip 그룹은 과목별 링크를 시험 순서로 보여주고 각 과목은 한 페이지다', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.goto('/')
  const group = page.locator('.nav-group', { has: page.locator('.nav-label', { hasText: '풀이 Tip' }) })
  await expect(group.locator('.nav-label')).toHaveText('풀이 Tip')
  await expect(group.getByRole('link')).toHaveText(subjects)
  await group.getByRole('link', { name: '창의수리 풀이 Tip' }).click()
  await expect(page).toHaveURL('/tips/creative-math')
  await expect(group.getByRole('link', { name: '창의수리 풀이 Tip' })).toHaveClass(/active/)
  await expect(page.locator('.workspace-bar strong')).toHaveText('풀이 Tip · 창의수리')
  await expect(page.getByRole('heading', { level: 1, name: '창의수리 풀이 Tip' })).toBeVisible()
  const article = page.getByRole('article')
  await expect(article.getByRole('heading', { level: 2 })).toHaveCount(1)
  await expect(article.getByRole('heading', { level: 2, name: 'SKCT 창의수리 30초 풀이법' })).toBeVisible()
  await expect(article.getByRole('heading', { level: 3, name: /거리·속력·시간\(거속시\) 유형별 30초 풀이/ })).toBeVisible()
  await expect(article.getByRole('table').first()).toBeVisible()
  await expect(article.getByRole('tab')).toHaveCount(0)
  await group.getByRole('link', { name: '언어추리 풀이 Tip' }).click()
  await expect(page).toHaveURL('/tips/verbal-reasoning')
  await expect(page.getByRole('heading', { level: 1, name: '언어추리 풀이 Tip' })).toBeVisible()
  await expect(article.getByRole('heading', { level: 2, name: /창의수리/ })).toHaveCount(0)
})

test('과목이 없는 풀이 Tip 주소는 첫 과목으로 보낸다', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.goto('/tips')
  await expect(page).toHaveURL('/tips/verbal-comprehension')
  await expect(page.getByRole('heading', { level: 1, name: '언어이해 풀이 Tip' })).toBeVisible()
  await page.goto('/tips/unknown')
  await expect(page).toHaveURL('/tips/verbal-comprehension')
})

test('모바일 화면에서도 과목별 풀이 Tip을 읽을 수 있고 가로로 넘치지 않는다', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 800 })
  await page.goto('/tips/data-interpretation')
  await expect(page).toHaveURL('/tips/data-interpretation')
  await expect(page.getByRole('heading', { level: 2, name: /자료해석/ })).toBeVisible()
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await expect(page.getByRole('link', { name: '자료해석 풀이 Tip' })).toBeVisible()
  // 상단 메뉴 줄이 화면보다 길어도 마지막 과목까지 가로 스크롤로 닿아야 합니다.
  await page.getByRole('link', { name: '수열추리 풀이 Tip' }).click({ timeout: 5_000 })
  await expect(page).toHaveURL('/tips/sequence-reasoning')
  await expect(page.getByRole('heading', { level: 1, name: '수열추리 풀이 Tip' })).toBeVisible()
})
