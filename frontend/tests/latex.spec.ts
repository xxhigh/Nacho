import { expect, test } from '@playwright/test'
import { readFileSync, readdirSync } from 'node:fs'
import { join } from 'node:path'
import type { Block } from '../src/types'

const rawBlock = (html: string): Block => ({ html, text: '', formulas: [] })

test('중첩된 텍스트와 구분자로 감싼 수식 및 줄 간격을 표시한다', async ({ page }) => {
  await page.goto('/tests/fixtures/content-block.html')
  await page.waitForFunction(() => typeof window.renderContentBlocks === 'function')
  await page.evaluate(async () => window.renderContentBlocks([
    { id: 'fraction', block: { html: String.raw`\text{확률은 }\dfrac{\text{16,560}}{\text{40,320}} = \dfrac{23}{56}\text{이다.}`, text: '', formulas: [] } },
    { id: 'nested', block: { html: String.raw`\text{A\text{\textasciitilde}C의 업무량은 }\dfrac{1}{\,\text{a}\,}\\\\[0.8em]\text{따라서 답은 }x\text{시간이다.}`, text: '', formulas: [] } },
    { id: 'delimiters', block: { html: String.raw`<p>확률은 \(\dfrac{\text{1}}{2}\)입니다.</p><span class="math-inline">\dfrac{\text{3}}{4}</span>`, text: '', formulas: [] } },
  ]))
  await expect(page.locator('[data-block-id="fraction"] .katex')).toHaveCount(1)
  await expect(page.locator('[data-block-id="fraction"]')).toContainText('확률은')
  await expect(page.locator('[data-block-id="nested"]')).toContainText('A~C의 업무량은')
  await expect(page.locator('[data-block-id="nested"] br')).toHaveCount(1)
  await expect(page.locator('[data-block-id="delimiters"] .katex')).toHaveCount(2)
  await expect(page.locator('.katex-error')).toHaveCount(0)
  await expect.poll(() => page.locator('main').evaluate(root => {
    const visible = root.cloneNode(true) as HTMLElement
    visible.querySelectorAll('.katex-mathml').forEach(node => node.remove())
    return /\\(?:text|dfrac)|\[0\.8em\]/.test(visible.textContent ?? '')
  })).toBe(false)
})

test('실제 문항의 문제·보기·해설에 TeX 명령이나 렌더링 오류가 남지 않는다', async ({ page }) => {
  test.setTimeout(120_000)
  const root = new URL('../../question_images/', import.meta.url)
  const blocks: Array<{ id: string; block: Block }> = []
  for (const exam of readdirSync(root)) {
    const examPath = join(root.pathname, exam)
    for (const number of readdirSync(examPath)) {
      if (!/^\d+$/.test(number)) continue
      const source = JSON.parse(readFileSync(join(examPath, number, 'source.json'), 'utf8'))
      const fields = [source.question, source.passage, ...(source.choices ?? []), source.explanation, source.tips]
      fields.forEach((field, index) => {
        if (field?.html && /\\(?:text|dfrac|Big|includegraphics)/.test(field.html)) {
          blocks.push({ id: `${exam}/${number}/${index}`, block: rawBlock(field.html) })
        }
      })
    }
  }
  expect(blocks.length).toBeGreaterThan(1000)
  await page.goto('/tests/fixtures/content-block.html')
  await page.waitForFunction(() => typeof window.renderContentBlocks === 'function')
  const failures: unknown[] = []
  for (let index = 0; index < blocks.length; index += 100) {
    await page.evaluate(items => window.renderContentBlocks(items), blocks.slice(index, index + 100))
    failures.push(...await page.locator('[data-block-id]').evaluateAll(sections => sections.flatMap(section => {
      const copy = section.cloneNode(true) as HTMLElement
      copy.querySelectorAll('.katex-mathml').forEach(node => node.remove())
      const text = copy.textContent ?? ''
      return copy.querySelector('.katex-error') || /\\(?:text|dfrac|Big|includegraphics)|\[(?:0\.[58]|1)em\]/.test(text)
        ? [{ id: section.getAttribute('data-block-id'), text: text.slice(0, 500), error: copy.querySelector('.katex-error')?.getAttribute('title') }] : []
    })))
  }
  await test.info().attach('latex-audit.json', { body: JSON.stringify({ checked: blocks.length, failures }, null, 2), contentType: 'application/json' })
  expect(failures).toEqual([])
})
