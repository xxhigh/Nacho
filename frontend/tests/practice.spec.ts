import { expect, test } from '@playwright/test'
import { readFileSync } from 'node:fs'

const exam = {
  id: '00000000-0000-0000-0000-000000000001', title: '2026 상반기 모의고사 1회', sourceKey: '2026_상_1',
  durationMinutes: 75, questionCount: 100, reviewCount: 0,
}

test.beforeEach(async ({ page }) => {
  if (process.env.E2E_REAL_API !== 'true') {
    const started = new Map<string, string>()
    await page.route('**/api/attempts/*/questions/*/start', route => {
      const key = route.request().url().replace(/\/start$/, '')
      if (!started.has(key)) started.set(key, new Date().toISOString())
      return route.fulfill({ json: { serverTime: new Date().toISOString(), openedAt: started.get(key), completedAt: null, elapsedMillis: null } })
    })
    await page.route('**/api/attempts/*/questions/*/complete', route => {
      const key = route.request().url().replace(/\/complete$/, '')
      const now = new Date().toISOString()
      return route.fulfill({ json: { serverTime: now, openedAt: started.get(key), completedAt: now,
        elapsedMillis: Date.parse(now) - Date.parse(started.get(key) ?? now) } })
    })
  }
  await page.route('**/api/auth/me', route => route.fulfill({ json: {
    id: '00000000-0000-0000-0000-000000000100',
    email: 'learner@example.com', displayName: '학습자', avatarUrl: '/google-avatar.svg', admin: false,
  } }))
  await page.route('**/google-avatar.svg', route => route.fulfill({
    contentType: 'image/svg+xml',
    body: '<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32"><rect width="32" height="32" fill="#EA002C"/></svg>',
  }))
  await page.route('**/api/auth/configuration', route => route.fulfill({ json: { googleEnabled: true } }))
  await page.route('**/api/auth/csrf', route => route.fulfill({ json: { token: 'test-csrf-token' } }))
  await page.route('**/api/auth/logout', route => route.fulfill({ status: 204 }))
})

test('Google 로그인 후에만 시험 목록에 접근하고 로그아웃하면 다시 차단한다', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.route('**/api/exams', route => route.fulfill({ json: [exam] }))
  await page.route('**/oauth2/authorization/google', route => route.fulfill({
    status: 302, headers: { location: '/' }, body: '',
  }))
  await page.goto('/login')
  await expect(page.getByRole('heading', { name: '로그인', exact: true })).toBeVisible()
  await expect(page.getByRole('navigation')).toHaveCount(0)
  await expect(page.getByRole('link', { name: 'Nacho 시험 연습으로 돌아가기' })).toHaveCount(0)
  await expect(page.locator('.login-brand-mark')).toHaveText('N')
  await expect(page.locator('.login-brand > span:last-child')).toHaveCSS('font-family', /Prisma/)
  await expect.poll(() => page.evaluate(() => document.fonts.check('16px Prisma'))).toBe(true)
  await expect(page.getByRole('button', { name: 'Google로 계속하기' })).toBeEnabled()
  const loginButton = page.getByRole('button', { name: 'Google로 계속하기' })
  await loginButton.focus()
  for (const key of ['Tab', 'Shift+Tab']) {
    await page.keyboard.press(key)
    await expect(loginButton).toBeFocused()
  }
  await page.screenshot({ path: '/private/tmp/skct-login-desktop.png', fullPage: true })

  await page.getByRole('button', { name: 'Google로 계속하기' }).click()
  await expect(page).toHaveURL('/')
  await expect(page.getByRole('heading', { name: exam.title })).toBeVisible()
  const accountMenu = page.getByRole('button', { name: '학습자 계정 메뉴' })
  await expect(accountMenu.getByRole('img', { name: '학습자 프로필 이미지' })).toBeVisible()
  await expect(accountMenu).toContainText('학습자')
  await expect(accountMenu).toContainText('learner@example.com')
  await accountMenu.click()
  await expect(page.getByRole('menuitem', { name: /설정/ })).toHaveAttribute('data-disabled', '')
  await expect(page.getByRole('menuitem', { name: '로그아웃', exact: true })).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('menuitem', { name: '로그아웃', exact: true })).toHaveCount(0)
  await accountMenu.click()

  await page.unroute('**/api/auth/me')
  await page.route('**/api/auth/me', route => route.fulfill({ status: 401, json: { message: '로그인이 필요합니다.' } }))
  await page.getByRole('menuitem', { name: '로그아웃', exact: true }).click()
  await expect(page).toHaveURL('/login')
  await page.goto('/')
  await expect(page).toHaveURL(/\/login\?redirect=/)
  expect(new URL(page.url()).searchParams.get('redirect')).toBe('/')

  for (const width of [320, 375, 414, 768, 1440]) {
    await page.goto('/login')
    await page.setViewportSize({ width, height: 1000 })
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    if (width === 375) await page.screenshot({ path: '/private/tmp/skct-login-mobile.png', fullPage: true })
  }
})

test('시험 목록은 작은 화면에서도 넘치지 않고 검색과 시작 안내를 제공한다', async ({ page }) => {
  await page.route('**/api/exams', route => route.fulfill({ json: [exam] }))
  await page.goto('/')
  await expect(page.locator('.brand-mark')).toHaveText('N')
  await expect(page.locator('.brand-copy')).toHaveCSS('font-family', /Prisma/)
  await expect(page.getByRole('heading', { name: exam.title })).toBeVisible()
  await expect(page.getByRole('link', { name: '문항 관리' })).toHaveCount(0)
  await expect(page.getByText('관리', { exact: true })).toHaveCount(0)
  for (const width of [768, 1024, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    const button = page.getByRole('button', { name: '시험 시작' })
    await expect(button).toBeVisible()
    expect(await button.evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true)
  }
  await page.getByRole('searchbox').fill('없는 회차')
  await expect(page.getByText('검색한 회차가 없습니다.', { exact: false })).toBeVisible()
  await page.getByRole('searchbox').fill('2026')
  for (const key of ['Tab', 'Shift+Tab']) {
    await page.keyboard.press(key)
    await expect(page.getByRole('searchbox')).toBeFocused()
  }
  await page.getByRole('button', { name: '시험 시작' }).click()
  await expect(page.getByRole('dialog')).toBeVisible()
  const focusedDialogElement = await page.evaluateHandle(() => document.activeElement)
  for (const key of ['Tab', 'Shift+Tab']) {
    await page.keyboard.press(key)
    expect(await page.evaluate(element => document.activeElement === element, focusedDialogElement)).toBe(true)
    await expect(page.getByRole('dialog')).toBeVisible()
  }
  await focusedDialogElement.dispose()
  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).not.toBeVisible()
})

test('회차 연습은 모드 설명을 보여주고 과목별 시작 전까지 시간을 멈춘다', async ({ page }) => {
  const id = '00000000-0000-0000-0000-000000000030'
  let currentSection = 1
  let sectionStartedAt: string | null = null
  let sectionDeadlineAt: string | null = null
  const names = ['언어이해', '자료해석']
  const block = (html: string) => ({ html, text: '', formulas: [] })
  await page.route('**/api/exams', route => route.fulfill({ json: [exam] }))
  await page.route(`**/api/exams/${exam.id}/attempts`, route => {
    expect(route.request().postDataJSON()).toEqual({ mode: 'EXAM_PRACTICE' })
    return route.fulfill({ status: 201, json: { id, token: 'e'.repeat(64) } })
  })
  await page.route(`**/api/attempts/${id}`, route => route.fulfill({ json: {
    id, examId: exam.id, mode: 'EXAM_PRACTICE', title: exam.title,
    serverTime: new Date().toISOString(), startedAt: new Date().toISOString(),
    deadlineAt: new Date(Date.now() + 4_500_000).toISOString(), sectionStartedAt, sectionDeadlineAt,
    sectionDurationMinutes: 15, currentSection, currentSectionName: names[currentSection - 1],
    totalQuestions: 2, answeredCount: 0, submittedAt: null, score: null,
    sections: names.map((name, index) => ({ number: index + 1, key: `section-${index + 1}`, name,
      firstQuestion: index * 20 + 1, lastQuestion: index * 20 + 20, questionCount: 1, answeredCount: 0,
      status: index + 1 === currentSection ? 'current' : index + 1 < currentSection ? 'completed' : 'locked',
    })),
    questions: sectionStartedAt ? [{ id: `q-${currentSection}`, number: (currentSection - 1) * 20 + 1,
      selected: [], flagged: false, multiple: false,
      content: { question: block('<p>시작 후에만 보이는 문제입니다.</p>'), passage: block(''),
        choices: [{ number: 1, content: block('첫 번째 보기') }] },
    }] : [],
  } }))
  await page.route(`**/api/attempts/${id}/sections/*/start`, route => {
    expect(route.request().headers()['x-attempt-token']).toBe('e'.repeat(64))
    expect(route.request().url()).toContain(`/sections/${currentSection}/start`)
    sectionStartedAt = new Date().toISOString()
    sectionDeadlineAt = new Date(Date.now() + 900_000).toISOString()
    return route.fulfill({ status: 204 })
  })
  await page.route(`**/api/attempts/${id}/sections/1/complete`, route => {
    currentSection = 2
    sectionStartedAt = null
    sectionDeadlineAt = null
    return route.fulfill({ status: 204 })
  })
  await page.goto('/')
  await page.getByRole('button', { name: '시험 시작' }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByRole('button', { name: '모의', exact: true })).toHaveAttribute('aria-pressed', 'true')
  await dialog.getByRole('button', { name: '모의', exact: true }).hover()
  await expect(page.getByRole('tooltip')).toContainText('다음 과목도 자동으로 시작됩니다.')
  await dialog.getByRole('button', { name: '연습', exact: true }).hover()
  await expect(page.getByRole('tooltip')).toContainText('시작 전까지 시간이 흐르지 않습니다.')
  await dialog.getByRole('button', { name: '연습', exact: true }).click()
  await expect(dialog.getByRole('button', { name: '연습', exact: true })).toHaveAttribute('aria-pressed', 'true')
  await dialog.getByRole('button', { name: '응시 시작' }).click()
  await expect(page).toHaveURL(`/attempts/${id}`)
  await expect(page.getByRole('button', { name: '언어이해 시작', exact: true })).toBeVisible()
  await expect(page.getByRole('timer', { name: '현재 영역 남은 시간' })).toContainText('15:00')
  await expect(page.getByRole('button', { name: '언어이해 영역 제출', exact: true })).toBeDisabled()
  await expect(page.locator('.exam-choices')).toHaveCount(0)
  await page.clock.install()
  await page.clock.fastForward(120_000)
  await expect(page.getByRole('timer', { name: '현재 영역 남은 시간' })).toContainText('15:00')
  await page.reload()
  await expect(page.getByRole('timer', { name: '현재 영역 남은 시간' })).toContainText('15:00')
  await page.getByRole('button', { name: '언어이해 시작', exact: true }).click()
  await expect(page.getByRole('heading', { name: '문제 1번', exact: true })).toBeVisible()
  await expect(page.getByRole('radio')).toBeEnabled()
  await page.clock.fastForward(5_000)
  await expect(page.getByRole('timer', { name: '현재 영역 남은 시간' })).toContainText('14:55')
  await page.getByRole('button', { name: '언어이해 영역 제출', exact: true }).click()
  await page.getByRole('dialog').getByRole('button', { name: '영역 제출', exact: true }).click()
  await expect(page.getByRole('button', { name: '자료해석 시작', exact: true })).toBeVisible()
  await expect(page.getByRole('timer', { name: '현재 영역 남은 시간' })).toContainText('15:00')
  await page.clock.fastForward(120_000)
  await expect(page.getByRole('timer', { name: '현재 영역 남은 시간' })).toContainText('15:00')
  await page.getByRole('button', { name: '자료해석 시작', exact: true }).click()
  await expect(page.getByRole('heading', { name: '문제 21번', exact: true })).toBeVisible()
})

test('과목과 세부 유형을 골라 20문항 연습을 시작한다', async ({ page }) => {
  const startedId = '00000000-0000-0000-0000-000000000020'
  const mediaId = '00000000-0000-0000-0000-000000000041'
  const now = new Date().toISOString()
  await page.route(`**/api/media/${mediaId}`, route => route.fulfill({
    contentType: 'image/jpeg',
    body: readFileSync(new URL('../../question_images/2024_하_3/61/attachment_10021.jpg', import.meta.url)),
  }))
  await page.route('**/api/practice/catalog', route => route.fulfill({ json: [
    {
      key: 'verbal-comprehension', name: '언어이해', count: 220, unclassifiedCount: 8,
      types: [
        { key: 'topic', name: '주제파악', count: 18 },
        { key: 'title', name: '제목찾기', count: 0 },
        { key: 'unclassified', name: '미분류', count: 8 },
      ],
    },
    {
      key: 'sequence-reasoning', name: '수열추리', count: 220, unclassifiedCount: 11,
      types: [
        { key: 'arithmetic-geometric', name: '등차‧등비 수열', count: 43 },
        { key: 'various-sequences', name: '여러 가지 수열', count: 161 },
        { key: 'special-sequence', name: '특수한 규칙 수열', count: 5 },
        { key: 'unclassified', name: '미분류', count: 11 },
      ],
    },
  ] }))
  await page.route('**/api/practice/attempts', async route => {
    expect(await route.request().postDataJSON()).toEqual({ subjectKey: 'verbal-comprehension', typeKey: 'topic', count: 18 })
    await route.fulfill({ status: 201, json: { id: startedId, token: 'p'.repeat(64) } })
  })
  await page.route(`**/api/attempts/${startedId}`, route => route.fulfill({ json: {
    id: startedId, examId: null, mode: 'PRACTICE', title: '언어이해 · 주제파악', serverTime: now, startedAt: now,
    deadlineAt: '2027-09-29T00:00:00.000Z', sectionStartedAt: now, sectionDeadlineAt: '2027-09-29T00:00:00.000Z',
    sectionDurationMinutes: 0, currentSection: 1, currentSectionName: '언어이해 · 주제파악', totalQuestions: 1,
    answeredCount: 0, submittedAt: null, score: null,
    sections: [{ number: 1, key: 'practice', name: '언어이해 · 주제파악', firstQuestion: 1, lastQuestion: 1, questionCount: 1, answeredCount: 0, status: 'current' }],
    questions: [{
      id: 'latex-question', number: 1, sourceNumber: 61, sourceTitle: '2024 하반기 모의고사 3회', selected: [], flagged: false, multiple: false,
      content: {
        question: { html: `\\text{전체의 }\\dfrac{1}{2}\\text{은 얼마인가?}<p>&lt;조건&gt;</p><img src="/api/media/${mediaId}" alt="조건 이미지">`, text: '', formulas: [] },
        passage: { html: '', text: '', formulas: [] },
        choices: [
          { number: 1, content: { html: '\\dfrac{1}{2}', text: '', formulas: [] } },
          { number: 2, content: { html: '\\dfrac{1}{3}', text: '', formulas: [] } },
        ],
      },
    }],
  } }))

  await page.goto('/practice')
  await expect(page.getByRole('heading', { name: '과목·유형별 연습' })).toBeVisible()
  await expect(page.getByRole('heading', { name: '언어이해' })).toBeVisible()
  const sequenceCard = page.locator('.practice-subject-card').filter({ hasText: '수열추리' })
  await expect(sequenceCard.getByRole('button', { name: '등차‧등비 수열 43' })).toBeEnabled()
  await expect(sequenceCard.getByRole('button', { name: '여러 가지 수열 161' })).toBeEnabled()
  await expect(sequenceCard.getByRole('button', { name: '특수한 규칙 수열 5' })).toBeEnabled()
  await expect(sequenceCard.getByRole('button', { name: '미분류 11' })).toBeEnabled()
  await expect(sequenceCard.locator('.practice-types')).toHaveCount(1)
  await expect(sequenceCard.getByText('등차등비수열')).toHaveCount(0)
  await expect(sequenceCard.getByRole('button', { name: /과목 연습/ })).toBeEnabled()
  await expect(page.getByRole('button', { name: /미분류 8/ })).toBeEnabled()
  await expect(page.getByText('유형을 판별할 수 없는 8문항은 ‘미분류’ 연습에 포함됩니다.')).toBeVisible()
  await expect(page.getByRole('button', { name: /제목찾기/ })).toBeDisabled()
  await page.getByRole('button', { name: /주제파악/ }).click()
  await expect(page).toHaveURL(`/attempts/${startedId}`)
  await expect(page.getByRole('heading', { name: '문제 1번' })).toBeVisible()
  await expect(page.locator('.exam-question-panel .katex')).toHaveCount(3)
  await expect(page.locator('.exam-question-panel')).toContainText('전체의')
  const conditionImage = page.getByRole('button', { name: '조건 이미지 원본 크기로 확대' })
  await expect.poll(() => conditionImage.evaluate((image: HTMLImageElement) => image.naturalWidth)).toBe(1704)
  for (const height of [720, 1000]) {
    await page.setViewportSize({ width: 1440, height })
    await expect.poll(() => conditionImage.evaluate((image: HTMLImageElement) => {
      const block = image.closest('.content-block') as HTMLElement
      const maxHeight = Math.min(innerHeight * 0.38, 360)
      const expectedWidth = Math.min(image.naturalWidth, block.clientWidth, maxHeight * image.naturalWidth / image.naturalHeight)
      return Math.abs(image.clientWidth - expectedWidth) <= 1
        && image.clientHeight <= maxHeight + 1
        && Math.abs(image.clientHeight - image.clientWidth * image.naturalHeight / image.naturalWidth) <= 1
    })).toBe(true)
  }
  await conditionImage.click()
  await expect(page.getByRole('dialog', { name: '문제 이미지 확대' })).toBeVisible()
  await expect(page.getByRole('dialog', { name: '문제 이미지 확대' }).getByRole('img')).toHaveJSProperty('clientWidth', 1704)
  await page.getByRole('button', { name: '확대 이미지 닫기' }).click()
  await expect.poll(() => page.locator('.exam-question-panel').evaluate(element => {
    const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT)
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      if (node.textContent?.includes('\\dfrac') && !(node.parentElement?.closest('.katex'))) return false
    }
    return true
  })).toBe(true)
  await expect.poll(() => page.evaluate(id => {
    const records = JSON.parse(localStorage.getItem('skct.attempts.v1') ?? '[]') as Array<{ id: string }>
    return records.some(record => record.id === id)
  }, startedId)).toBe(true)
})

test('문제별 최단 기록과 누적 시간을 표시하고 이동·제출 시 시간을 확정한다', async ({ page }) => {
  const id = '00000000-0000-0000-0000-000000000060'
  const base = Date.now()
  let elapsed = 0
  const now = () => new Date(base + elapsed).toISOString()
  const block = (html: string) => ({ html, text: '', formulas: [] })
  const questions = [1, 2].map(number => ({
    id: `timed-${number}`, number, sourceNumber: number, sourceTitle: '시간 기록 원문',
    selected: [] as number[], flagged: false, multiple: number === 2,
    openedAt: null as string | null, completedAt: null as string | null, elapsedMillis: null as number | null,
    fastestElapsedMillis: number === 1 ? 40_000 : null, pausedMillis: 0,
    content: { question: block(`<p>${number}번 시간 기록 문제입니다.</p>`), passage: block(''),
      choices: [1, 2].map(number => ({ number, content: block(`${number}번 보기`) })) },
  }))
  let completionFails = true
  await page.clock.install({ time: new Date(base) })
  await page.addInitScript(({ id }) => localStorage.setItem('skct.attempts.v1', JSON.stringify([
    { id, token: 't'.repeat(64), title: '문제별 시간 연습', createdAt: new Date().toISOString(), submitted: false,
      ownerId: '00000000-0000-0000-0000-000000000100' },
  ])), { id })
  await page.route(`**/api/attempts/${id}`, route => route.fulfill({ json: {
    id, mode: 'PRACTICE', examId: null, title: '문제별 시간 연습', serverTime: now(), startedAt: new Date(base).toISOString(),
    deadlineAt: now(), sectionStartedAt: new Date(base).toISOString(), sectionDeadlineAt: now(), sectionDurationMinutes: 0,
    currentSection: 1, currentSectionName: '언어이해', totalQuestions: 2,
    answeredCount: questions.filter(question => question.selected.length).length, submittedAt: null, score: null,
    sections: [{ number: 1, key: 'practice', name: '언어이해', firstQuestion: 1, lastQuestion: 2, questionCount: 2,
      answeredCount: questions.filter(question => question.selected.length).length, status: 'current' }], questions,
  } }))
  for (const question of questions) {
    await page.route(`**/api/attempts/${id}/questions/${question.id}/start`, route => {
      question.openedAt ??= now()
      return route.fulfill({ json: { serverTime: now(), openedAt: question.openedAt, completedAt: question.completedAt, elapsedMillis: question.elapsedMillis } })
    })
    await page.route(`**/api/attempts/${id}/answers/${question.id}`, route => {
      question.selected = route.request().postDataJSON().selected
      return route.fulfill({ status: 204 })
    })
    await page.route(`**/api/attempts/${id}/questions/${question.id}/complete`, route => {
      if (completionFails) return route.fulfill({ status: 503, json: { message: '풀이 시간 저장에 실패했습니다.' } })
      question.completedAt = now()
      question.elapsedMillis = base + elapsed - Date.parse(question.openedAt!)
      return route.fulfill({ json: { serverTime: now(), openedAt: question.openedAt, completedAt: question.completedAt, elapsedMillis: question.elapsedMillis } })
    })
  }
  const result = () => ({ id, mode: 'PRACTICE', title: '문제별 시간 연습', score: 1, total: 2, submittedAt: now(),
    questions: questions.map(question => ({ ...question, answers: [1], correct: question.number === 1,
      explanation: block('풀이 시간 해설'), tips: block('') })),
  })
  await page.route(`**/api/attempts/${id}/submit`, route => {
    const question = questions[1]!
    question.completedAt = now()
    question.elapsedMillis = base + elapsed - Date.parse(question.openedAt!)
    return route.fulfill({ json: result() })
  })
  await page.route(`**/api/attempts/${id}/result`, route => route.fulfill({ json: result() }))

  await page.goto(`/attempts/${id}`)
  await expect(page.locator('.question-panel-head')).toContainText('최단 풀이 시간: 00:40')
  await expect(page.getByRole('radio').first()).toBeEnabled()
  elapsed += 25_000
  await page.clock.fastForward(25_000)
  await expect(page.getByRole('timer', { name: '이번 문제 풀이 시간' })).toHaveText('이번 풀이 시간: 00:25')
  await page.reload()
  await expect(page.getByRole('timer', { name: '이번 문제 풀이 시간' })).toHaveText('이번 풀이 시간: 00:25')
  elapsed += 20_000
  await page.clock.fastForward(20_000)
  await page.locator('.exam-choice').first().click()
  await expect(page.getByRole('radio').first()).toBeChecked()
  await page.getByRole('button', { name: /다음 문제/ }).click()
  await expect(page.getByRole('alert')).toContainText('풀이 시간 저장에 실패했습니다.')
  await expect(page.getByRole('heading', { name: '문제 1번' })).toBeVisible()
  completionFails = false
  await page.getByRole('button', { name: /다음 문제/ }).click()
  await expect(page.getByRole('heading', { name: '문제 2번' })).toBeVisible()
  expect(questions[0]!.elapsedMillis).toBe(45_000)
  await expect(page.locator('.question-panel-head')).toContainText('최단 풀이 시간: 없음')
  await expect(page.getByRole('checkbox').first()).toBeEnabled()
  await expect(page.getByRole('timer', { name: '이번 문제 풀이 시간' })).toHaveText('이번 풀이 시간: 00:00')
  elapsed += 10_000
  await page.clock.fastForward(10_000)
  await page.locator('.exam-choice').first().click()
  elapsed += 20_000
  await page.clock.fastForward(20_000)
  await page.locator('.exam-choice').nth(1).click()
  await expect(page.getByRole('checkbox').nth(1)).toBeChecked()
  await expect(page.getByRole('timer', { name: '이번 문제 풀이 시간' })).toHaveText('이번 풀이 시간: 00:30')
  await page.getByRole('button', { name: /연습 마치기/ }).click()
  await page.getByRole('button', { name: '연습 제출 확인', exact: true }).click()
  elapsed += 20_000
  await page.clock.fastForward(20_000)
  await page.getByRole('button', { name: '최종 제출', exact: true }).click()
  await expect(page).toHaveURL(`/results/${id}`)
  await expect(page.getByLabel('1번 풀이 시간: 00:45')).toHaveText('00:45')
  await expect(page.getByLabel('2번 풀이 시간: 00:50')).toHaveText('00:50')
  await page.getByRole('button', { name: '2번 오답', exact: true }).click()
  await expect(page.locator('.review-detail-card header')).toContainText('풀이 시간: 00:50')
})

test('연습 중 정답 및 해설 팝업은 X 버튼으로만 닫히고 열려 있는 동안 풀이 시간과 영역 시간을 멈춘다', async ({ page }) => {
  const id = '00000000-0000-0000-0000-000000000070'
  const base = Date.now()
  let elapsed = 0
  let mode = 'EXAM_PRACTICE'
  const iso = (time: number) => new Date(time).toISOString()
  const block = (html: string) => ({ html, text: '', formulas: [] })
  const state = { sectionStartedAt: base, openedAt: null as number | null, pausedMillis: 0, reviewOpenedAt: null as number | null }
  const sectionDeadline = () => iso(state.sectionStartedAt + 15 * 60_000)
  await page.clock.install({ time: new Date(base) })
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.addInitScript(({ id }) => localStorage.setItem('skct.attempts.v1', JSON.stringify([
    { id, token: 't'.repeat(64), title: '해설 보기 연습', createdAt: new Date().toISOString(), submitted: false,
      ownerId: '00000000-0000-0000-0000-000000000100' },
  ])), { id })
  await page.route(`**/api/attempts/${id}`, route => route.fulfill({ json: {
    id, mode, examId: exam.id, title: '해설 보기 연습', serverTime: iso(base + elapsed), startedAt: iso(base),
    deadlineAt: iso(base + 75 * 60_000), sectionStartedAt: iso(state.sectionStartedAt), sectionDeadlineAt: sectionDeadline(),
    sectionDurationMinutes: 15, currentSection: 1, currentSectionName: '언어이해', totalQuestions: 1, answeredCount: 0,
    submittedAt: null, score: null,
    sections: [{ number: 1, key: 'verbal-comprehension', name: '언어이해', firstQuestion: 1, lastQuestion: 20, questionCount: 1,
      answeredCount: 0, status: 'current' }],
    questions: [{ id: 'review-1', number: 1, sourceNumber: 1, sourceTitle: null, selected: [], flagged: false, multiple: false,
      openedAt: state.openedAt === null ? null : iso(state.openedAt), completedAt: null, elapsedMillis: null,
      fastestElapsedMillis: null, pausedMillis: state.pausedMillis,
      content: { question: block('<p>해설 보기 문제입니다.</p>'), passage: block(''),
        choices: [1, 2].map(number => ({ number, content: block(`${number}번 보기`) })) } }],
    reviewQuestionId: state.reviewOpenedAt === null ? null : 'review-1',
    reviewOpenedAt: state.reviewOpenedAt === null ? null : iso(state.reviewOpenedAt),
  } }))
  await page.route(`**/api/attempts/${id}/questions/review-1/start`, route => {
    state.openedAt ??= base + elapsed
    return route.fulfill({ json: { serverTime: iso(base + elapsed), openedAt: iso(state.openedAt), completedAt: null, elapsedMillis: null } })
  })
  await page.route(`**/api/attempts/${id}/questions/review-1/review/open`, route => {
    state.reviewOpenedAt ??= base + elapsed
    return route.fulfill({ json: { serverTime: iso(base + elapsed), reviewOpenedAt: iso(state.reviewOpenedAt), answers: [2],
      explanation: block('<p>2번이 정답인 이유입니다.</p>'), tips: block('<p>선택지를 먼저 읽습니다.</p>') } })
  })
  await page.route(`**/api/attempts/${id}/questions/review-1/review/close`, route => {
    const paused = base + elapsed - (state.reviewOpenedAt ?? base + elapsed)
    state.pausedMillis += paused
    state.sectionStartedAt += paused
    state.reviewOpenedAt = null
    return route.fulfill({ json: { serverTime: iso(base + elapsed), deadlineAt: iso(base + 75 * 60_000 + state.pausedMillis),
      sectionStartedAt: iso(state.sectionStartedAt), sectionDeadlineAt: sectionDeadline(), pausedMillis: state.pausedMillis } })
  })
  const pass = async (millis: number) => { elapsed += millis; await page.clock.fastForward(millis) }
  const questionTimer = page.locator('.question-time-summary [role="timer"]')
  const sectionTimer = page.locator('.topbar-timer strong')
  const dialog = page.locator('dialog.answer-review-dialog')
  const reviewButton = page.getByRole('button', { name: '정답 및 해설 보기', exact: true })

  await page.goto(`/attempts/${id}`)
  await expect(page.getByRole('radio').first()).toBeEnabled()
  await pass(25_000)
  await expect(questionTimer).toHaveText('이번 풀이 시간: 00:25')
  await expect(sectionTimer).toHaveText('14:35')
  const reviewBox = await reviewButton.boundingBox()
  const nextBox = await page.locator('.question-footer .exam-button.primary').boundingBox()
  expect(reviewBox!.x + reviewBox!.width).toBeLessThanOrEqual(nextBox!.x)
  expect(Math.abs(reviewBox!.y - nextBox!.y)).toBeLessThan(4)

  await reviewButton.click()
  await expect(dialog).toBeVisible()
  await expect(dialog.locator('.answer-review-body > p')).toHaveText('정답: 2')
  await expect(dialog).toContainText('2번이 정답인 이유입니다.')
  await expect(dialog).toContainText('선택지를 먼저 읽습니다.')
  await pass(60_000)
  await expect(questionTimer).toHaveText('이번 풀이 시간: 00:25')
  await expect(sectionTimer).toHaveText('14:35')

  // Only the X button may dismiss the popup.
  await page.keyboard.press('Escape')
  await page.keyboard.press('Escape')
  await page.mouse.click(5, 5)
  await expect(dialog).toBeVisible()
  await page.reload()
  await expect(dialog).toBeVisible()
  await expect(dialog).toContainText('2번이 정답인 이유입니다.')
  await pass(30_000)
  await expect(questionTimer).toHaveText('이번 풀이 시간: 00:25')
  await expect(sectionTimer).toHaveText('14:35')

  const closeButton = dialog.getByRole('button', { name: '정답 및 해설 닫기', exact: true })
  const closeBox = await closeButton.boundingBox()
  const dialogBox = await dialog.boundingBox()
  expect(closeBox!.x).toBeGreaterThan(dialogBox!.x + dialogBox!.width / 2)
  expect(closeBox!.y - dialogBox!.y).toBeLessThan(60)
  await closeButton.click()
  await expect(dialog).toBeHidden()
  expect(state.pausedMillis).toBe(90_000)
  await expect(questionTimer).toHaveText('이번 풀이 시간: 00:25')
  await expect(sectionTimer).toHaveText('14:35')
  await pass(5_000)
  await expect(questionTimer).toHaveText('이번 풀이 시간: 00:30')
  await expect(sectionTimer).toHaveText('14:30')

  mode = 'EXAM'
  await page.reload()
  await expect(page.getByRole('radio').first()).toBeEnabled()
  await expect(reviewButton).toHaveCount(0)
})

test('모바일에서는 응시기록만 접근할 수 있다', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 900 })
  await page.goto('/')

  await expect(page).toHaveURL('/history')
  await expect(page.getByRole('heading', { name: '응시기록', exact: true })).toBeVisible()
  await expect(page.getByRole('link', { name: '시험 연습' })).toHaveCount(0)
  await expect(page.getByRole('link', { name: '문항 관리' })).toHaveCount(0)
  await expect(page.getByRole('link', { name: 'Nacho, 응시기록' })).toBeVisible()

  await page.goto('/attempts/mobile-blocked-attempt')
  await expect(page).toHaveURL('/history')
  await page.goto('/admin')
  await expect(page).toHaveURL('/history')
})

test('관리 메뉴는 관리자 계정에만 표시한다', async ({ page }) => {
  await page.unroute('**/api/auth/me')
  await page.route('**/api/auth/me', route => route.fulfill({ json: {
    id: '00000000-0000-0000-0000-000000000200',
    email: 'admin@example.com', displayName: '관리자', avatarUrl: null, admin: true,
  } }))
  await page.route('**/api/exams', route => route.fulfill({ json: [] }))

  await page.goto('/')
  await expect(page.getByRole('navigation').getByRole('link', { name: '문항 관리' })).toBeVisible()
  await expect(page.locator('.exam-library-empty').getByRole('link', { name: '문항 관리' })).toBeVisible()
})

test('관리자가 미분류 문항을 확인하고 유형을 지정한다', async ({ page }) => {
  const questionId = '00000000-0000-0000-0000-000000000075'
  await page.unroute('**/api/auth/me')
  await page.route('**/api/auth/me', route => route.fulfill({ json: {
    id: '00000000-0000-0000-0000-000000000200',
    email: 'admin@example.com', displayName: '관리자', avatarUrl: null, admin: true,
  } }))
  await page.route('**/api/admin/classifications/unclassified?limit=20', route => route.fulfill({ json: {
    total: 1,
    questions: [{
      id: questionId, title: '2024 하반기 모의고사 2회', sourceKey: '2024_하_2', number: 75,
      subjectKey: 'verbal-reasoning', subjectName: '언어추리',
      content: {
        question: { html: '<p>다음 조건에 맞는 배열을 고르시오.</p>', text: '', formulas: [] },
        passage: { html: '<p>A는 B보다 앞에 있다.</p>', text: '', formulas: [] },
        choices: [
          { number: 1, content: { html: 'A-B-C', text: '', formulas: [] } },
          { number: 2, content: { html: 'B-A-C', text: '', formulas: [] } },
        ],
      },
      types: [{ key: 'ordering', name: '배열하기' }, { key: 'matching', name: '매칭' }],
    }],
  } }))
  await page.route(`**/api/admin/questions/${questionId}/classification`, async route => {
    expect(await route.request().postDataJSON()).toEqual({ typeKey: 'ordering' })
    await route.fulfill({ status: 204 })
  })

  await page.goto('/admin')
  await page.getByLabel('관리자 키').fill('admin-secret')
  await page.getByRole('button', { name: '미분류 문항 불러오기' }).click()
  const item = page.locator('.classification-item')
  await expect(item).toContainText('2024 하반기 모의고사 2회 · 75번')
  await expect(item).toContainText('다음 조건에 맞는 배열을 고르시오.')
  await item.getByLabel('문제 유형').selectOption('ordering')
  await item.getByRole('button', { name: '유형 저장' }).click()
  await expect(page.locator('.classification-item')).toHaveCount(0)
  await expect(page.getByText('분류 대기 0문항')).toBeVisible()
})

test('불러오기 실패와 빈 목록을 구분한다', async ({ page }) => {
  await page.route('**/api/exams', route => route.fulfill({ status: 503, json: { message: '시험 목록을 불러오지 못했습니다.' } }))
  await page.goto('/')
  await expect(page.getByRole('alert')).toContainText('시험 목록을 불러오지 못했습니다.')
  await page.route('**/api/exams', route => route.fulfill({ json: [] }))
  await page.getByRole('button', { name: '다시 불러오기' }).click()
  await expect(page.getByRole('heading', { name: '등록된 시험이 없습니다.' })).toBeVisible()
  await expect(page.getByText('응시 가능한 시험이 등록될 때까지 기다려주세요.')).toBeVisible()
  await expect(page.getByRole('link', { name: '문항 관리' })).toHaveCount(0)
})

test('응시기록은 서버의 제출 상태를 반영해 결과 보기로 연결한다', async ({ page }) => {
  const id = '00000000-0000-0000-0000-000000000009'
  const activeId = '00000000-0000-0000-0000-000000000012'
  await page.addInitScript(({ id, activeId }) => localStorage.setItem('skct.attempts.v1', JSON.stringify([
    { id, token: 'b'.repeat(64), title: '기록 테스트 시험', createdAt: '2026-09-18T08:00:00.000Z', submitted: false, ownerId: '00000000-0000-0000-0000-000000000100' },
    { id: activeId, token: 'e'.repeat(64), title: '미제출 시험', createdAt: '2026-09-18T09:00:00.000Z', submitted: false, ownerId: '00000000-0000-0000-0000-000000000100' },
    { id: 'other-user', token: 'f'.repeat(64), title: '다른 계정의 시험', createdAt: '2026-09-18T09:00:00.000Z', submitted: true, ownerId: '00000000-0000-0000-0000-000000000200' },
  ])), { id, activeId })
  await page.route('**/api/exams', route => route.fulfill({ json: [exam] }))
  await page.route(`**/api/attempts/${id}/status`, route => route.fulfill({ json: {
    id, submittedAt: '2026-09-18T08:30:00.000Z', score: 72,
  } }))
  await page.route(`**/api/attempts/${activeId}/status`, route => route.fulfill({ json: {
    id: activeId, submittedAt: null, score: null,
  } }))

  await page.goto('/')
  await expect(page.getByRole('heading', { name: '최근 응시' })).toHaveCount(0)
  await page.getByRole('link', { name: '응시기록', exact: true }).click()
  await expect(page).toHaveURL('/history')
  await expect(page.getByRole('heading', { name: '응시기록' })).toBeVisible()
  await expect(page.getByText('기록 테스트 시험')).toBeVisible()
  await expect(page.getByText('결과 보기')).toBeVisible()
  await expect(page.getByRole('link', { name: '결과 보기' })).toHaveAttribute('href', `/results/${id}`)
  await expect(page.getByText('미제출 시험')).toBeVisible()
  await expect(page.getByText('다른 계정의 시험')).toHaveCount(0)
  await expect(page.getByText('결과 없음')).toBeVisible()
  await expect(page.locator(`a[href="/attempts/${activeId}"]`)).toHaveCount(0)
})

test('최종 제출은 남은 시간과 관계없이 서버에서 시험을 종료한다', async ({ page }) => {
  const id = '00000000-0000-0000-0000-000000000011'
  const block = (html: string) => ({ html, text: '', formulas: [] })
  const question = {
    id: 'final-question', number: 81, selected: [], flagged: false, multiple: false,
    content: { question: block('<p>최종 제출 테스트 문제입니다.</p>'), passage: block(''), choices: [
      { number: 1, content: block('첫 번째 보기') }, { number: 2, content: block('두 번째 보기') },
    ] },
  }
  const submittedAt = '2026-09-21T05:00:00.000Z'
  const result = { id, title: '최종 제출 테스트', score: 0, total: 1, submittedAt, questions: [] }
  let submitCalled = false

  await page.addInitScript(({ id }) => localStorage.setItem('skct.attempts.v1', JSON.stringify([
    { id, token: 'd'.repeat(64), title: '최종 제출 테스트', createdAt: new Date().toISOString(), submitted: false, ownerId: '00000000-0000-0000-0000-000000000100' },
  ])), { id })
  await page.route(`**/api/attempts/${id}`, route => route.fulfill({ json: {
    id, examId: exam.id, title: '최종 제출 테스트', serverTime: new Date().toISOString(), startedAt: new Date().toISOString(),
    deadlineAt: new Date(Date.now() + 3_600_000).toISOString(), sectionStartedAt: new Date().toISOString(),
    sectionDeadlineAt: new Date(Date.now() + 800_000).toISOString(), sectionDurationMinutes: 15,
    currentSection: 5, currentSectionName: '수열추리', totalQuestions: 100, answeredCount: 0,
    submittedAt: null, score: null, sections: [
      { number: 5, key: 'sequence-reasoning', name: '수열추리', firstQuestion: 81, lastQuestion: 100, questionCount: 1, answeredCount: 0, status: 'current' },
    ], questions: [question],
  } }))
  await page.route(`**/api/attempts/${id}/submit`, route => {
    expect(route.request().headers()['x-csrf-token']).toBe('test-csrf-token')
    submitCalled = true
    return route.fulfill({ json: result })
  })
  await page.route(`**/api/attempts/${id}/result`, route => route.fulfill({ json: result }))

  await page.goto(`/attempts/${id}`)
  await expect(page.getByRole('timer', { name: '현재 영역 남은 시간' })).not.toContainText('00:00')
  await page.getByLabel('메모 내용').fill('마지막 문제 메모')
  await page.evaluate(key => localStorage.setItem(key, 'drawing-data'), `skct.attempt.${id}.drawing`)
  await page.getByRole('button', { name: '수열추리 시험 제출', exact: true }).click()
  await page.getByRole('button', { name: '시험 제출 확인', exact: true }).click()
  await page.getByRole('button', { name: '최종 제출', exact: true }).click()
  await expect.poll(() => submitCalled).toBe(true)
  await expect(page).toHaveURL(`/results/${id}`)
  expect(await page.evaluate(() => Object.keys(localStorage).filter(key => /\.(memo|drawing)$/.test(key)))).toEqual([])
  await expect(page.getByRole('region', { name: '채점 결과' })).toBeVisible()
  await expect.poll(() => page.evaluate(({ id }) => {
    const records = JSON.parse(localStorage.getItem('skct.attempts.v1') ?? '[]') as Array<{ id: string; submitted: boolean }>
    return records.find(record => record.id === id)?.submitted
  }, { id })).toBe(true)
  await page.getByRole('link', { name: '응시기록', exact: true }).click()
  await expect(page).toHaveURL('/history')
  await expect(page.getByText('결과 보기')).toBeVisible()
  await expect(page.locator(`a[href="/attempts/${id}"]`)).toHaveCount(0)
})

test('응시 결과를 다섯 영역으로 구분하고 선택한 오답 풀이를 표시한다', async ({ page }) => {
  const id = '00000000-0000-0000-0000-000000000010'
  const block = (html: string) => ({ html, text: '', formulas: [] })
  const questions = Array.from({ length: 100 }, (_, index) => {
    const number = index + 1
    const correct = number % 2 === 1
    return {
      id: `review-${number}`, number, correct,
      selected: correct ? [2] : number === 2 ? [1] : [], answers: [2],
      content: {
        passage: block(''), question: block(`<p>${number}번 복습 문제입니다.</p>`),
        choices: [1, 2, 3, 4, 5].map(choice => ({ number: choice, content: block(`${choice}번 선택지`) })),
      },
      explanation: block(`<p>${number}번 문제 해설입니다.</p>`), tips: block(''),
    }
  })
  await page.addInitScript(({ id }) => localStorage.setItem('skct.attempts.v1', JSON.stringify([
    { id, token: 'c'.repeat(64), title: '결과 테스트 시험', createdAt: '2026-09-21T08:00:00.000Z', submitted: true, ownerId: '00000000-0000-0000-0000-000000000100' },
  ])), { id })
  await page.route(`**/api/attempts/${id}/result`, route => route.fulfill({ json: {
    id, title: '결과 테스트 시험', score: 50, total: 100, submittedAt: '2026-09-21T09:15:00.000Z', questions,
  } }))

  await page.goto(`/results/${id}`)
  const resultTable = page.getByRole('table', { name: '영역별 문항 결과' })
  await expect(resultTable.getByRole('row')).toHaveCount(6)
  for (const section of ['언어이해', '자료해석', '창의수리', '언어추리', '수열추리']) {
    await expect(resultTable.getByRole('rowheader').filter({ hasText: section })).toBeVisible()
  }
  await expect(resultTable.getByRole('rowheader').first()).toHaveText('언어이해')
  await expect(resultTable.getByText('1–20')).toHaveCount(0)
  await expect(resultTable.getByRole('row').nth(1)).toContainText('정답 10')
  await expect(resultTable.getByRole('row').nth(1)).toContainText('오답 10')
  await expect(page.locator('.result-question-number.correct', { hasText: '1' }).first()).toBeVisible()
  const incorrectQuestion = page.getByRole('button', { name: '2번 오답', exact: true })
  await incorrectQuestion.hover()
  await expect.poll(() => incorrectQuestion.evaluate((element) => {
    const colorProbe = document.createElement('div')
    colorProbe.style.backgroundColor = 'var(--color-error)'
    document.body.append(colorProbe)
    const expected = getComputedStyle(colorProbe).backgroundColor
    const actual = getComputedStyle(element).backgroundColor
    colorProbe.remove()
    return actual === expected
  })).toBe(true)
  await incorrectQuestion.click()
  const review = page.getByRole('region', { name: '풀이 돌아보기' })
  await expect(review.getByRole('heading', { name: '2번 문제' })).toBeVisible()
  await expect(review).toContainText('내 답 1 · 정답 2')
  await expect(review).toContainText('2번 문제 해설입니다.')
  await expect(review.locator('.incorrect-text')).toHaveText('오답')
  const correctQuestion = page.getByRole('button', { name: '1번 정답', exact: true })
  await correctQuestion.click()
  await expect(correctQuestion).toHaveAttribute('aria-pressed', 'true')
  await expect(incorrectQuestion).toHaveAttribute('aria-pressed', 'false')
  await expect(review.getByRole('heading', { name: '1번 문제' })).toBeVisible()
  await expect(review.locator('.correct-text')).toHaveText('정답')
  await expect(review).toContainText('내 답 2 · 정답 2')
  await expect(review).toContainText('1번 문제 해설입니다.')
  for (const width of [320, 768, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  }
})

test('연습 결과표는 긴 풀이를 스크롤해도 화면에 남고 처음 위치로 돌아온다', async ({ page }) => {
  const id = '00000000-0000-0000-0000-000000000011'
  const block = (html: string) => ({ html, text: '', formulas: [] })
  const questions = Array.from({ length: 20 }, (_, index) => {
    const number = index + 1
    return {
      id: `pinned-${number}`, number, correct: number % 2 === 1, selected: [1], answers: [number % 2 === 1 ? 1 : 2], elapsedMillis: 30_000,
      content: {
        passage: block(''), question: block(`<p>${number}번 복습 문제입니다.</p>`),
        choices: [1, 2, 3, 4, 5].map(choice => ({ number: choice, content: block(`${choice}번 선택지`) })),
      },
      explanation: block(Array.from({ length: 60 }, (_, line) => `<p>${number}번 해설 ${line + 1}번째 문단입니다.</p>`).join('')), tips: block(''),
    }
  })
  await page.addInitScript(({ id }) => localStorage.setItem('skct.attempts.v1', JSON.stringify([
    { id, token: 'd'.repeat(64), title: '언어이해 · 주제파악', createdAt: '2026-09-21T08:00:00.000Z', submitted: true, ownerId: '00000000-0000-0000-0000-000000000100' },
  ])), { id })
  await page.route(`**/api/attempts/${id}/result`, route => route.fulfill({ json: {
    id, mode: 'PRACTICE', title: '언어이해 · 주제파악', score: 10, total: 20, submittedAt: '2026-09-21T09:15:00.000Z', questions,
  } }))

  for (const viewport of [{ width: 1440, height: 900 }, { width: 390, height: 800 }]) {
    await page.setViewportSize(viewport)
    await page.goto(`/results/${id}`)
    const overview = page.getByRole('region', { name: '연습 문항 결과' })
    const review = page.getByRole('region', { name: '풀이 돌아보기' })
    await expect(overview).toBeVisible()
    const restingTop = (await overview.boundingBox())!.y
    // The centre of the box hits the box's own content only when nothing is painted over it.
    const uncovered = () => overview.evaluate((element) => {
      const box = element.getBoundingClientRect()
      return box.top >= 0 && box.bottom <= innerHeight
        && element.contains(document.elementFromPoint(box.left + box.width / 2, box.top + box.height / 2))
    })

    await page.getByRole('button', { name: '2번 오답', exact: true }).click()
    const heading = review.getByRole('heading', { name: '풀이 돌아보기' })
    await expect(review.getByRole('heading', { name: '2번 문제' })).toBeVisible()
    await expect.poll(uncovered).toBe(true)
    await expect.poll(async () => (await heading.boundingBox())!.y >= (await overview.boundingBox())!.y + (await overview.boundingBox())!.height - 1).toBe(true)

    await review.locator('.explanation').evaluate(element => element.scrollIntoView({ block: 'end' }))
    await expect.poll(async () => (await heading.boundingBox())!.y < 0).toBe(true)
    await expect.poll(uncovered).toBe(true)
    await page.getByRole('button', { name: '3번 정답', exact: true }).click()
    await expect(review.getByRole('heading', { name: '3번 문제' })).toBeVisible()
    await expect.poll(uncovered).toBe(true)

    await page.evaluate(() => {
      scrollTo(0, 0)
      document.querySelector('.workspace')!.scrollTop = 0
    })
    await expect.poll(async () => Math.round((await overview.boundingBox())!.y)).toBe(Math.round(restingTop))
  }
})

test('실제 PostgreSQL 문항으로 시작·저장·재접속·제출·복습한다', async ({ page }) => {
  test.skip(process.env.E2E_REAL_API !== 'true', '실행 중인 백엔드와 가져온 문항이 필요합니다.')
  await page.goto('/')
  await expect(page.getByRole('button', { name: '시험 시작' }).first()).toBeVisible()
  await page.screenshot({ path: '/private/tmp/skct-home-desktop.png', fullPage: true })
  await page.getByRole('button', { name: '시험 시작' }).first().click()
  await page.getByRole('button', { name: '응시 시작', exact: true }).click()
  await expect(page).toHaveURL(/\/attempts\//)
  const firstChoice = page.locator('.exam-choices input').first()
  await expect(firstChoice).toBeVisible()
  await page.locator('.exam-choice').first().click()
  await expect(page.locator('.question-meta [role="status"]')).toContainText('답안이 저장되었습니다.')
  await page.reload()
  await expect(page.locator('.exam-choices input').first()).toBeChecked()
  await page.getByRole('button', { name: '검토 문항 표시' }).click()
  await expect(page.locator('.question-meta [role="status"]')).toContainText('답안이 저장되었습니다.')
  for (const width of [768, 1024, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  }
  const images = page.locator('.exam-question-panel img')
  if (await images.count()) await expect.poll(() => images.first().evaluate(el => (el as HTMLImageElement).naturalWidth)).toBeGreaterThan(0)
  await page.screenshot({ path: '/private/tmp/skct-attempt-desktop.png', fullPage: true })
  for (const section of ['언어이해', '자료해석', '창의수리', '언어추리']) {
    await page.getByRole('button', { name: `${section} 영역 제출`, exact: true }).click()
    await page.getByRole('button', { name: '영역 제출', exact: true }).click()
  }
  await page.getByRole('button', { name: '수열추리 시험 제출', exact: true }).click()
  await page.getByRole('button', { name: '시험 제출 확인', exact: true }).click()
  await page.getByRole('button', { name: '최종 제출', exact: true }).click()
  await expect(page).toHaveURL(/\/results\//)
  await expect(page.getByRole('region', { name: '채점 결과' })).toBeVisible()
  const wrongQuestion = page.locator('.result-question-number.incorrect').first()
  if (await wrongQuestion.count()) {
    await wrongQuestion.click()
    await expect(page.getByRole('heading', { name: '해설', exact: true })).toBeVisible()
  }
})

test('답안 저장 실패 시 선택을 되돌리고 재선택으로 복구한다', async ({ page }) => {
  const id = '00000000-0000-0000-0000-000000000002'
  const block = (html: string) => ({ html, text: '', formulas: [] })
  const questions = Array.from({ length: 20 }, (_, index) => ({
    id: index === 0 ? 'question' : `question-${index + 1}`, number: index + 1,
    selected: [], flagged: false, multiple: false,
    content: { question: block(`<p>${index + 1}번 테스트 문제의 내용을 확인하세요.</p>`), passage: block(''), choices: [
      { number: 1, content: block('첫 번째 보기') }, { number: 2, content: block('두 번째 보기') },
      { number: 3, content: block('세 번째 보기') }, { number: 4, content: block('네 번째 보기') },
      { number: 5, content: block('다섯 번째 보기') },
    ] },
  }))
  await page.addInitScript(({ id }) => localStorage.setItem('skct.attempts.v1', JSON.stringify([
    { id, token: 'a'.repeat(64), title: '테스트 시험', createdAt: new Date().toISOString(), submitted: false, ownerId: '00000000-0000-0000-0000-000000000100' },
  ])), { id })
  await page.route(`**/api/attempts/${id}`, route => route.fulfill({ json: {
    id, examId: exam.id, title: '테스트 시험', serverTime: new Date().toISOString(), startedAt: new Date().toISOString(),
    deadlineAt: new Date(Date.now() + 6_000_000).toISOString(), sectionStartedAt: new Date().toISOString(),
    sectionDeadlineAt: new Date(Date.now() + 900_000).toISOString(), sectionDurationMinutes: 15,
    currentSection: 1, currentSectionName: '언어이해', totalQuestions: 100, answeredCount: 0,
    submittedAt: null, score: null, sections: [
      { number: 1, key: 'verbal-comprehension', name: '언어이해', firstQuestion: 1, lastQuestion: 20, questionCount: 20, answeredCount: 0, status: 'current' },
      { number: 2, key: 'data-interpretation', name: '자료해석', firstQuestion: 21, lastQuestion: 40, questionCount: 20, answeredCount: 0, status: 'locked' },
      { number: 3, key: 'creative-math', name: '창의수리', firstQuestion: 41, lastQuestion: 60, questionCount: 20, answeredCount: 0, status: 'locked' },
      { number: 4, key: 'verbal-reasoning', name: '언어추리', firstQuestion: 61, lastQuestion: 80, questionCount: 20, answeredCount: 0, status: 'locked' },
      { number: 5, key: 'sequence-reasoning', name: '수열추리', firstQuestion: 81, lastQuestion: 100, questionCount: 20, answeredCount: 0, status: 'locked' },
    ],
    questions,
  } }))
  await page.route(`**/api/attempts/${id}/answers/question`, route => route.fulfill({ status: 503, json: { message: '저장에 실패했습니다.' } }))
  await page.goto(`/attempts/${id}`)
  await expect(page.getByRole('heading', { name: '문제 1번', exact: true })).toBeVisible()
  await expect(page.getByText('OMR 답안지')).toHaveCount(0)
  await expect(page.getByRole('button', { name: '이전 문제' })).toHaveCount(0)
  const memo = page.getByLabel('메모 내용')
  await memo.fill('ABC 1번 문제 풀이 메모')
  await expect(memo).toHaveValue('abc 1번 문제 풀이 메모')
  await memo.press('Tab')
  await expect(memo).toBeFocused()
  await memo.press('Shift+Tab')
  await expect(memo).toBeFocused()
  await expect.poll(() => page.evaluate(key => localStorage.getItem(key), `skct.attempt.${id}.memo`)).toBe('abc 1번 문제 풀이 메모')
  await page.reload()
  await expect(memo).toHaveValue('abc 1번 문제 풀이 메모')
  await page.locator('#memo-panel').getByRole('button', { name: '초기화', exact: true }).click()
  await expect(memo).toHaveValue('')
  await expect.poll(() => page.evaluate(key => localStorage.getItem(key), `skct.attempt.${id}.memo`)).toBeNull()

  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.getByRole('tab', { name: '그림판' }).click()
  await expect(page.getByRole('group', { name: '그림판 색상' })).toHaveCount(0)
  const canvas = page.getByLabel('그림판 캔버스')
  const canvasBox = await canvas.boundingBox()
  expect(canvasBox).not.toBeNull()
  if (canvasBox) {
    await page.mouse.move(canvasBox.x + 20, canvasBox.y + 20)
    await page.mouse.down()
    await page.mouse.move(canvasBox.x + 80, canvasBox.y + 60, { steps: 4 })
    await page.mouse.up()
  }
  await expect.poll(() => page.evaluate(key => localStorage.getItem(key), `skct.attempt.${id}.drawing`)).not.toBeNull()
  await page.reload()
  await page.getByRole('tab', { name: '그림판' }).click()
  await expect.poll(() => canvas.evaluate(element => {
    const canvasElement = element as HTMLCanvasElement
    const pixels = canvasElement.getContext('2d')?.getImageData(0, 0, canvasElement.width, canvasElement.height).data
    return pixels ? pixels.some((value, index) => index % 4 === 3 && value > 0) : false
  })).toBe(true)
  await page.locator('#drawing-panel').getByRole('button', { name: '초기화', exact: true }).click()
  await expect.poll(() => page.evaluate(key => localStorage.getItem(key), `skct.attempt.${id}.drawing`)).toBeNull()

  const calculatorOutput = page.getByRole('status', { name: '계산기 결과' })
  await page.keyboard.type('12.5+2.5')
  await page.keyboard.press('Enter')
  await expect(calculatorOutput).toHaveText('15')
  await page.keyboard.type('7')
  await expect(calculatorOutput).toHaveText('7')
  await page.keyboard.type('15')
  await page.keyboard.press('Backspace')
  await expect(calculatorOutput).toHaveText('71')
  await page.keyboard.press('Backspace')
  await page.keyboard.type('15')
  await expect(calculatorOutput).toHaveText('715')
  await page.keyboard.press('Backspace')
  await page.keyboard.press('Backspace')
  await page.keyboard.press('Backspace')
  await expect(calculatorOutput).toHaveText('0')
  await page.keyboard.type('15')
  await page.keyboard.press('Escape')
  await expect(calculatorOutput).toHaveText('15')
  const deleteDigitButton = page.getByRole('button', { name: '마지막 숫자 삭제' })
  await deleteDigitButton.focus()
  for (const key of ['Tab', 'Shift+Tab']) {
    await page.keyboard.press(key)
    await expect(deleteDigitButton).toBeFocused()
  }
  await page.keyboard.press('Escape')
  await expect(calculatorOutput).toHaveText('15')
  await deleteDigitButton.click()
  await expect(calculatorOutput).toHaveText('1')
  await page.getByRole('button', { name: '계산기 전체 삭제' }).click()
  await expect(calculatorOutput).toHaveText('0')

  await page.evaluate(() => {
    for (const [key, code] of [['7', 'Numpad7'], ['*', 'NumpadMultiply'], ['6', 'Numpad6'], ['Enter', 'NumpadEnter']]) {
      window.dispatchEvent(new KeyboardEvent('keydown', { key, code, bubbles: true }))
    }
  })
  await expect(calculatorOutput).toHaveText('42')
  await page.getByRole('button', { name: '계산기 전체 삭제' }).click()
  for (const key of ['9', '÷', '3', '=']) await page.getByRole('button', { name: key, exact: true }).click()
  await expect(calculatorOutput).toHaveText('3')
  await page.getByRole('button', { name: '계산기 전체 삭제' }).click()
  await page.getByRole('button', { name: '9', exact: true }).click()
  await page.getByRole('button', { name: '제곱근' }).click()
  await expect(calculatorOutput).toHaveText('3')

  for (const width of [768, 1024, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  }
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.screenshot({ path: '/private/tmp/skct-attempt-mock.png', fullPage: true })
  await page.locator('.exam-choice').first().click()
  await expect(page.getByRole('alert')).toContainText('저장에 실패했습니다.')
  await expect(page.getByRole('radio').first()).not.toBeChecked()
  await page.route(`**/api/attempts/${id}/answers/question`, route => route.fulfill({ status: 204 }))
  await page.locator('.exam-choice').first().click()
  await expect(page.getByRole('alert')).toHaveCount(0)
  await expect(page.getByRole('radio').first()).toBeChecked()
  await expect(page.getByRole('radio').first()).toBeEnabled()
  await page.getByRole('radio').first().focus()
  await expect(page.getByRole('radio').first()).toBeFocused()
  await page.keyboard.type('8*23')
  await page.keyboard.press('Tab')
  await page.keyboard.press('Backspace')
  await page.keyboard.press('Enter')
  await expect(calculatorOutput).toHaveText('16')
  await page.evaluate(() => {
    for (const [key, code] of [['4', 'Numpad4'], ['+', 'NumpadAdd'], ['5', 'Numpad5'], ['Enter', 'NumpadEnter']]) {
      document.activeElement?.dispatchEvent(new KeyboardEvent('keydown', { key, code, bubbles: true }))
    }
  })
  await expect(calculatorOutput).toHaveText('9')
  await page.getByRole('tab', { name: '메모장' }).click()
  await memo.focus()
  await page.keyboard.type('123')
  await expect(memo).toHaveValue('123')
  await expect(calculatorOutput).toHaveText('9')
  await memo.fill('NEXT Problem')
  await page.getByRole('button', { name: '7', exact: true }).click()
  await page.evaluate(key => localStorage.setItem(key, 'drawing-data'), `skct.attempt.${id}.drawing`)
  await page.getByRole('button', { name: '다음 문제', exact: false }).click()
  await expect(page.getByRole('heading', { name: '문제 2번', exact: true })).toBeVisible()
  await expect(memo).toHaveValue('')
  await expect(calculatorOutput).toHaveText('0')
  await expect.poll(() => page.evaluate(key => localStorage.getItem(key), `skct.attempt.${id}.drawing`)).toBeNull()
  await page.reload()
  await expect(page.getByRole('heading', { name: '문제 2번', exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: '이전 문제' })).toHaveCount(0)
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
