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

test('풀이 Tip의 물결표(~)는 취소선이 아니라 글자 그대로 보인다', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 1000 })
  for (const key of ['verbal-comprehension', 'data-interpretation', 'creative-math', 'verbal-reasoning', 'sequence-reasoning']) {
    await page.goto(`/tips/${key}`)
    await expect(page.getByRole('article').getByRole('heading', { level: 2 })).toBeVisible()
    await expect(page.getByRole('article').locator('del, s, strike')).toHaveCount(0)
  }
  await page.goto('/tips/verbal-reasoning')
  await expect(page.getByRole('article')).toContainText('~B → ~A')
})

test('과목이 없는 풀이 Tip 주소는 첫 과목으로 보낸다', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.goto('/tips')
  await expect(page).toHaveURL('/tips/verbal-comprehension')
  await expect(page.getByRole('heading', { level: 1, name: '언어이해 풀이 Tip' })).toBeVisible()
  await page.goto('/tips/unknown')
  await expect(page).toHaveURL('/tips/verbal-comprehension')
})

test('작은 화면에서는 햄버거 메뉴를 열어 과목별 풀이 Tip을 고르고 선택하면 닫힌다', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 800 })
  await page.goto('/tips/data-interpretation')
  await expect(page).toHaveURL('/tips/data-interpretation')
  await expect(page.getByRole('heading', { level: 2, name: /자료해석/ })).toBeVisible()
  const openButton = page.getByRole('button', { name: '메뉴 열기' })
  await expect(openButton).toBeVisible()
  await expect(openButton).toHaveAttribute('aria-expanded', 'false')
  await expect(page.getByRole('link', { name: '수열추리 풀이 Tip' })).toBeHidden()
  await openButton.click()
  const closeButton = page.getByRole('button', { name: '메뉴 닫기' })
  await expect(closeButton).toHaveAttribute('aria-expanded', 'true')
  const navigation = page.getByRole('navigation', { name: '주 메뉴' })
  await expect(navigation.getByText('풀이 Tip', { exact: true })).toBeVisible()
  await expect(navigation.getByRole('link')).toHaveText(['응시기록', ...subjects])
  await expect(navigation.getByRole('link', { name: '자료해석 풀이 Tip' })).toHaveClass(/active/)
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await navigation.getByRole('link', { name: '수열추리 풀이 Tip' }).click()
  await expect(page).toHaveURL('/tips/sequence-reasoning')
  await expect(page.getByRole('heading', { level: 1, name: '수열추리 풀이 Tip' })).toBeVisible()
  await expect(openButton).toHaveAttribute('aria-expanded', 'false')
  await expect(page.getByRole('link', { name: '수열추리 풀이 Tip' })).toBeHidden()
  await openButton.click()
  await expect(page.getByRole('link', { name: '언어이해 풀이 Tip' })).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('link', { name: '언어이해 풀이 Tip' })).toBeHidden()
  await expect(openButton).toHaveAttribute('aria-expanded', 'false')

  // 사이드바가 생기기 전(1024px 미만)의 중간 폭에서도 같은 햄버거 메뉴를 씁니다.
  await page.setViewportSize({ width: 800, height: 1000 })
  await expect(openButton).toBeVisible()
  await expect(page.getByRole('link', { name: '시험 연습' })).toBeHidden()
  await openButton.click()
  await expect(navigation.getByRole('link', { name: '시험 연습' })).toBeVisible()
  await expect(navigation.getByRole('link', { name: '창의수리 풀이 Tip' })).toBeVisible()
  await page.locator('.menu-backdrop').click({ position: { x: 5, y: 990 } })
  await expect(page.getByRole('link', { name: '시험 연습' })).toBeHidden()
})
