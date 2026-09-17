import { expect, test } from '@playwright/test'

const exam = {
  id: '00000000-0000-0000-0000-000000000001', title: '2026 상반기 모의고사 1회', sourceKey: '2026_상_1',
  durationMinutes: 90, questionCount: 100, reviewCount: 0,
}

test('시험 목록은 작은 화면에서도 넘치지 않고 검색과 시작 안내를 제공한다', async ({ page }) => {
  await page.route('**/api/exams', route => route.fulfill({ json: [exam] }))
  await page.goto('/')
  await expect(page.getByRole('heading', { name: exam.title })).toBeVisible()
  for (const width of [320, 375, 414, 768, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    const button = page.getByRole('button', { name: '시험 시작' })
    await expect(button).toBeVisible()
    expect(await button.evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true)
  }
  await page.getByRole('searchbox').fill('없는 회차')
  await expect(page.getByText('검색한 회차가 없습니다.', { exact: false })).toBeVisible()
  await page.getByRole('searchbox').fill('2026')
  await page.getByRole('button', { name: '시험 시작' }).click()
  await expect(page.getByRole('dialog')).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).not.toBeVisible()
})

test('불러오기 실패와 빈 목록을 구분한다', async ({ page }) => {
  await page.route('**/api/exams', route => route.fulfill({ status: 503, json: { message: '시험 목록을 불러오지 못했습니다.' } }))
  await page.goto('/')
  await expect(page.getByRole('alert')).toContainText('시험 목록을 불러오지 못했습니다.')
  await page.route('**/api/exams', route => route.fulfill({ json: [] }))
  await page.getByRole('button', { name: '다시 불러오기' }).click()
  await expect(page.getByRole('heading', { name: '등록된 시험이 없습니다.' })).toBeVisible()
})

test('실제 PostgreSQL 문항으로 시작·저장·재접속·제출·복습한다', async ({ page }) => {
  test.skip(process.env.E2E_REAL_API !== 'true', '실행 중인 백엔드와 가져온 문항이 필요합니다.')
  await page.goto('/')
  await expect(page.getByRole('button', { name: '시험 시작' }).first()).toBeVisible()
  await page.screenshot({ path: '/private/tmp/skct-home-desktop.png', fullPage: true })
  await page.getByRole('button', { name: '시험 시작' }).first().click()
  await page.getByRole('button', { name: '응시 시작', exact: true }).click()
  await expect(page).toHaveURL(/\/attempts\//)
  const firstChoice = page.locator('.choices input').first()
  await expect(firstChoice).toBeVisible()
  await firstChoice.check()
  await expect(page.getByRole('status')).toContainText('답안이 저장되었습니다.')
  await page.reload()
  await expect(page.locator('.choices input').first()).toBeChecked()
  await page.getByRole('button', { name: '나중에 검토' }).click()
  await expect(page.getByRole('status')).toContainText('답안이 저장되었습니다.')
  for (const width of [320, 375, 414, 768, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  }
  const images = page.locator('.question-sheet img')
  if (await images.count()) await expect.poll(() => images.first().evaluate(el => (el as HTMLImageElement).naturalWidth)).toBeGreaterThan(0)
  await page.screenshot({ path: '/private/tmp/skct-attempt-desktop.png', fullPage: true })
  await page.setViewportSize({ width: 375, height: 900 })
  await page.screenshot({ path: '/private/tmp/skct-attempt-mobile.png', fullPage: true })
  await page.getByRole('button', { name: '답안 제출', exact: true }).click()
  await page.getByRole('button', { name: '최종 제출' }).click()
  await expect(page).toHaveURL(/\/results\//)
  await expect(page.getByRole('region', { name: '채점 결과' })).toBeVisible()
  await page.getByLabel('오답만 보기').uncheck()
  await page.locator('summary').first().click()
  await expect(page.getByRole('heading', { name: '해설', exact: true }).first()).toBeVisible()
})

test('답안 저장 실패 시 선택을 되돌리고 재선택으로 복구한다', async ({ page }) => {
  const id = '00000000-0000-0000-0000-000000000002'
  const block = (html: string) => ({ html, text: '', formulas: [] })
  await page.addInitScript(({ id }) => localStorage.setItem('skct.attempts.v1', JSON.stringify([
    { id, token: 'a'.repeat(64), title: '테스트 시험', createdAt: new Date().toISOString(), submitted: false },
  ])), { id })
  await page.route(`**/api/attempts/${id}`, route => route.fulfill({ json: {
    id, examId: exam.id, title: '테스트 시험', serverTime: new Date().toISOString(), startedAt: new Date().toISOString(),
    deadlineAt: new Date(Date.now() + 60_000).toISOString(), submittedAt: null, score: null,
    questions: [{ id: 'question', number: 1, selected: [], flagged: false, multiple: false,
      content: { question: block('<p>정답을 고르세요.</p>'), passage: block(''), choices: [
        { number: 1, content: block('첫 번째') }, { number: 2, content: block('두 번째') },
      ] } }],
  } }))
  await page.route(`**/api/attempts/${id}/answers/question`, route => route.fulfill({ status: 503, json: { message: '저장에 실패했습니다.' } }))
  await page.goto(`/attempts/${id}`)
  await page.getByRole('radio').first().click()
  await expect(page.getByRole('alert')).toContainText('저장에 실패했습니다.')
  await expect(page.getByRole('radio').first()).not.toBeChecked()
  await page.route(`**/api/attempts/${id}/answers/question`, route => route.fulfill({ status: 204 }))
  await page.getByRole('radio').first().check()
  await expect(page.getByRole('status')).toContainText('답안이 저장되었습니다.')
  await expect(page.getByRole('radio').first()).toBeChecked()
})

test('관리자 이미지 업로드와 조회 및 중복 제거', async ({ request }) => {
  test.skip(process.env.E2E_REAL_API !== 'true', '실행 중인 백엔드가 필요합니다.')
  const headers = { 'X-Admin-Token': process.env.E2E_ADMIN_TOKEN ?? 'local-development-admin-change-me' }
  const buffer = Buffer.from('R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7', 'base64')
  const uploaded = await request.post('/api/admin/media', { headers, multipart: { file: { name: 'pixel.gif', mimeType: 'image/gif', buffer } } })
  expect(uploaded.status()).toBe(201)
  const data = await uploaded.json() as { id: string; url: string }
  const image = await request.get(data.url)
  expect(image.headers()['content-type']).toContain('image/gif')
  expect(await image.body()).toEqual(buffer)
  const repeated = await request.post('/api/admin/media', { headers, multipart: { file: { name: 'renamed.gif', mimeType: 'image/gif', buffer } } })
  expect((await repeated.json()).id).toBe(data.id)
  const rejected = await request.post('/api/admin/media', { headers, multipart: { file: { name: 'bad.png', mimeType: 'image/png', buffer: Buffer.from('<svg onload="bad()"/>') } } })
  expect(rejected.status()).toBe(400)
})
