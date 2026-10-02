import { expect, test } from '@playwright/test'
import { readFileSync } from 'node:fs'

const policy = readFileSync(new URL('../nginx.conf', import.meta.url), 'utf8')
  .match(/add_header Content-Security-Policy "([^"]+)" always;/)?.[1]
if (!policy) throw new Error('Nginx CSP header is missing')
const googleAvatar = 'https://lh3.googleusercontent.com/a/test-avatar=s96-c'
const imageBytes = Buffer.from('R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7', 'base64')
const font = readFileSync(new URL('../node_modules/katex/dist/fonts/KaTeX_Size1-Regular.woff2', import.meta.url)).toString('base64')

test('운영 CSP는 인라인 폰트와 Google 프로필 이미지를 허용하고 다른 외부 주소는 차단한다', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.addInitScript(() => {
    const violations: { directive: string; uri: string }[] = []
    Object.assign(window, { cspViolations: violations })
    document.addEventListener('securitypolicyviolation', event => {
      violations.push({ directive: event.effectiveDirective, uri: event.blockedURI })
    })
  })
  await page.route('**/api/auth/me', route => route.fulfill({ json: {
    id: 'csp-learner', email: 'learner@example.com', displayName: '학습자', avatarUrl: googleAvatar, admin: false,
  } }))
  await page.route('**/api/auth/configuration', route => route.fulfill({ json: { googleEnabled: true } }))
  await page.route('**/api/practice/catalog', route => route.fulfill({ json: [] }))
  await page.route(googleAvatar, route => route.fulfill({ contentType: 'image/gif', body: imageBytes }))
  // Vite normally omits the production Nginx header; enforce the real policy on this document.
  await page.route('**/practice', async route => {
    const response = await route.fetch()
    await route.fulfill({ response, headers: { ...response.headers(), 'content-security-policy': policy } })
  })
  await page.goto('/practice')
  await expect(page.getByRole('img', { name: '학습자 프로필 이미지' })).toHaveJSProperty('naturalWidth', 1)
  const status = await page.evaluate(async base64 => {
    const face = new FontFace('CspFont', `url(data:font/woff2;base64,${base64})`)
    await face.load()
    document.fonts.add(face)
    return face.status
  }, font)
  expect(status).toBe('loaded')
  const resourceViolations = await page.evaluate(() =>
    (window as typeof window & { cspViolations: { directive: string; uri: string }[] })
      .cspViolations.filter(event => ['font-src', 'img-src'].includes(event.directive)))
  expect(resourceViolations).toEqual([])

  await page.evaluate(() => new Promise<void>(resolve => {
    const image = new Image()
    image.onerror = () => resolve()
    image.src = 'https://example.invalid/avatar.gif'
  }))
  await expect.poll(() => page.evaluate(() =>
    (window as typeof window & { cspViolations: { directive: string; uri: string }[] })
      .cspViolations.some(event => event.directive === 'img-src' && event.uri.startsWith('https://example.invalid'))))
    .toBe(true)
})
