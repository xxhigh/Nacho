<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'
import DOMPurify from 'dompurify'
import katex from 'katex'
import renderMathInElement from 'katex/contrib/auto-render'
import type { Block } from '../types'

const props = defineProps<{ block?: Block }>()
const root = ref<HTMLElement>()
const imageDialog = ref<HTMLDialogElement>()
const expandedImage = ref<{ src: string; alt: string }>()
const latexPattern = /\\(?:d?frac|tfrac|sqrt|text|mathrm|mathbf|mathit|operatorname|Big|big|left|right|overline|underline|vec|sum|prod|lim|log|ln|sin|cos|tan|cdot|times|div|pm|mp|leq|geq|neq|approx|infty|angle|includegraphics)|(?:^|[^\\])[_^](?:\{|\d|[A-Za-z])/

function isEscaped(source: string, index: number) {
  let slashes = 0
  while (index > 0 && source[--index] === '\\') slashes++
  return slashes % 2 === 1
}

function closingBrace(source: string, opening: number) {
  let depth = 0
  for (let index = opening; index < source.length; index++) {
    if (source[index] === '{' && !isEscaped(source, index)) depth++
    else if (source[index] === '}' && !isEscaped(source, index) && --depth === 0) return index
  }
  return -1
}

function plainTexText(source: string): string {
  let value = source
  for (let start = value.indexOf('\\text{'); start >= 0; start = value.indexOf('\\text{')) {
    const end = closingBrace(value, start + 5)
    if (end < 0) {
      value = value.slice(0, start) + plainTexText(value.slice(start + 6))
      break
    }
    value = value.slice(0, start) + plainTexText(value.slice(start + 6, end)) + value.slice(end + 1)
  }
  return value
    .replace(/\\textasciitilde\s*/g, '~')
    .replace(/\\([%&#_$])/g, '$1')
    .replace(/\\[,!;:]|\\ /g, ' ')
    .replace(/\s+/g, ' ')
}

function katexSpan(source: string) {
  const span = document.createElement('span')
  span.className = 'math-inline'
  span.dataset.katexRendered = 'true'
  katex.render(source, span, { displayMode: false, throwOnError: false, trust: false, maxExpand: 1000 })
  return span
}

async function expandImage(image: HTMLImageElement) {
  expandedImage.value = {
    src: image.getAttribute('src') ?? '',
    alt: image.getAttribute('alt') || '문제 이미지',
  }
  await nextTick()
  imageDialog.value?.showModal()
}

function closeImage() {
  imageDialog.value?.close()
  expandedImage.value = undefined
}

// Older source records store a whole Korean sentence as raw `\text{...}` rather than HTML.
// Keeping that wrapper in KaTeX makes the sentence one unbreakable formula, so unwrap prose and
// render only the mathematical segments with KaTeX.
function renderLegacyLatex(node: Text) {
  const source = node.data.trim()
  if (!source || !latexPattern.test(source)) return
  const fragment = document.createDocumentFragment()
  let cursor = 0
  let mathStart = 0
  let depth = 0

  function appendMath(end: number) {
    const math = source.slice(mathStart, end).trim()
    if (!math || !math.replace(/\\[,!;:]|\\ |\s/g, '')) return
    if (/[가-힣]/.test(math) && !latexPattern.test(math)) {
      // Some imported prose has an orphaned closing brace from an editor's TeX wrapper.
      let braces = 0
      const prose = math.split('').filter((character, index) => {
        if (isEscaped(math, index)) return true
        if (character === '{') braces++
        if (character === '}') {
          if (braces === 0) return false
          braces--
        }
        return true
      }).join('')
      fragment.append(prose)
    } else fragment.append(katexSpan(math))
  }

  while (cursor < source.length) {
    // Text inside a fraction or another grouped expression belongs to that formula.
    if (depth === 0 && source.startsWith('\\text{', cursor)) {
      const end = closingBrace(source, cursor + 5)
      if (end < 0) {
        appendMath(cursor)
        fragment.append(plainTexText(source.slice(cursor + 6)))
        mathStart = source.length
        break
      }
      appendMath(cursor)
      const prose = document.createTextNode(plainTexText(source.slice(cursor + 6, end)))
      fragment.append(prose)
      renderLegacyLatex(prose)
      cursor = end + 1
      mathStart = cursor
      continue
    }
    if (depth === 0) {
      const rest = source.slice(cursor)
      const image = rest.match(/^\\includegraphics(?:\[[^\]]*])?\{[^}]*}/)
      const lineBreak = rest.match(/^(?:\\\\)+(?:\s*\[\d*\.?\d+(?:em|ex|pt|px|cm|mm)\])?/)
      if (image || lineBreak) {
        appendMath(cursor)
        if (lineBreak && fragment.childNodes.length && fragment.lastChild?.nodeName !== 'BR') {
          fragment.append(document.createElement('br'))
        }
        cursor += (image ?? lineBreak)![0].length
        mathStart = cursor
        continue
      }
    }
    if (source[cursor] === '{' && !isEscaped(source, cursor)) depth++
    else if (source[cursor] === '}' && !isEscaped(source, cursor)) depth = Math.max(0, depth - 1)
    cursor++
  }
  appendMath(source.length)
  node.replaceWith(fragment)
}

// Legacy line breaks must be removed before auto-render: the final slash in
// \\\\[0.5em] would otherwise be mistaken for a display-math delimiter.
function renderLegacyBreaks(node: Text) {
  const source = node.data
  const fragment = document.createDocumentFragment()
  let start = 0
  let cursor = 0
  let depth = 0
  while (cursor < source.length) {
    const lineBreak = depth === 0 ? source.slice(cursor).match(/^(?:\\\\)+(?:\s*\[\d*\.?\d+(?:em|ex|pt|px|cm|mm)\])?/) : null
    if (lineBreak) {
      fragment.append(source.slice(start, cursor), document.createElement('br'))
      cursor += lineBreak[0].length
      start = cursor
      continue
    }
    if (source[cursor] === '{' && !isEscaped(source, cursor)) depth++
    else if (source[cursor] === '}' && !isEscaped(source, cursor)) depth = Math.max(0, depth - 1)
    cursor++
  }
  if (!start) return
  fragment.append(source.slice(start))
  node.replaceWith(fragment)
}

watch(() => props.block, async () => {
  await nextTick()
  if (!root.value) return
  const sanitized = DOMPurify.sanitize(props.block?.html ?? '', {
    USE_PROFILES: { html: true, mathMl: true },
    FORBID_TAGS: ['style', 'iframe', 'form', 'input', 'button', 'a', 'video', 'audio'],
    FORBID_ATTR: ['style', 'srcset'],
  })
  const fragment = document.createElement('template')
  fragment.innerHTML = sanitized
  for (const image of fragment.content.querySelectorAll('img')) {
    if (!/^\/api\/media\/[0-9a-f-]{36}$/.test(image.getAttribute('src') ?? '')) {
      image.remove()
      continue
    }
    image.setAttribute('loading', 'eager')
    image.setAttribute('decoding', 'async')
    image.setAttribute('tabindex', '0')
    image.setAttribute('role', 'button')
    image.setAttribute('title', '원본 크기로 확대')
    image.setAttribute('aria-label', `${image.getAttribute('alt') || '문제 이미지'} 원본 크기로 확대`)
    image.addEventListener('click', () => void expandImage(image))
    image.addEventListener('keydown', event => {
      if (event.key !== 'Enter' && event.key !== ' ') return
      event.preventDefault()
      void expandImage(image)
    })
  }
  root.value.replaceChildren(fragment.content)
  const mathSpans = Array.from(root.value.querySelectorAll<HTMLElement>('span'))
  for (const element of mathSpans) {
    if (element.dataset.katexRendered || element.closest('.katex')) continue
    const source = element.textContent?.trim() ?? ''
    const markedAsMath = element.classList.contains('math-inline') || element.classList.contains('math-display')
    if (!source || !markedAsMath) continue
    katex.render(source, element, {
      displayMode: element.classList.contains('math-display'),
      throwOnError: false,
      trust: false,
      maxExpand: 1000,
    })
  }
  const breakWalker = document.createTreeWalker(root.value, NodeFilter.SHOW_TEXT)
  const breakNodes: Text[] = []
  for (let node = breakWalker.nextNode(); node; node = breakWalker.nextNode()) breakNodes.push(node as Text)
  for (const node of breakNodes) {
    if (!node.parentElement?.closest('.math-inline, .math-display, .katex')) renderLegacyBreaks(node)
  }
  renderMathInElement(root.value, {
    delimiters: [{ left: '$$', right: '$$', display: true }, { left: '\\[', right: '\\]', display: true }, { left: '\\(', right: '\\)', display: false }],
    throwOnError: false,
    trust: false,
    maxExpand: 1000,
    ignoredClasses: ['katex'],
  })
  const textWalker = document.createTreeWalker(root.value, NodeFilter.SHOW_TEXT)
  const rawTextNodes: Text[] = []
  for (let node = textWalker.nextNode(); node; node = textWalker.nextNode()) rawTextNodes.push(node as Text)
  for (const node of rawTextNodes) {
    if (!node.parentElement?.closest('.math-inline, .math-display, .katex')) renderLegacyLatex(node)
  }
}, { immediate: true })
</script>

<template>
  <div ref="root" class="content-block"></div>
  <dialog ref="imageDialog" class="content-image-dialog" aria-label="문제 이미지 확대" @click.self="closeImage" @close="expandedImage = undefined">
    <button type="button" aria-label="확대 이미지 닫기" @click="closeImage">닫기</button>
    <img v-if="expandedImage" :src="expandedImage.src" :alt="expandedImage.alt" />
  </dialog>
</template>
