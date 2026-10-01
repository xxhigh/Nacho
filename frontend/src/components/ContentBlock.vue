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
const latexPattern = /\\(?:d?frac|tfrac|sqrt|text|mathrm|mathbf|mathit|operatorname|Big|big|left|right|overline|underline|vec|sum|prod|lim|log|ln|sin|cos|tan|cdot|times|div|pm|mp|leq|geq|neq|approx|infty|angle)|(?:^|[^\\])[_^](?:\{|\d|[A-Za-z])/

function closingBrace(source: string, opening: number) {
  let depth = 0
  for (let index = opening; index < source.length; index++) {
    if (source[index] === '{' && source[index - 1] !== '\\') depth++
    else if (source[index] === '}' && source[index - 1] !== '\\' && --depth === 0) return index
  }
  return -1
}

function plainTexText(source: string): string {
  let value = source
  for (let start = value.indexOf('\\text{'); start >= 0; start = value.indexOf('\\text{')) {
    const end = closingBrace(value, start + 5)
    if (end < 0) break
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
  if (!source.includes('\\text{')) {
    node.replaceWith(katexSpan(source))
    return
  }

  const fragment = document.createDocumentFragment()
  let cursor = 0
  while (cursor < source.length) {
    if (source.startsWith('\\text{', cursor)) {
      const end = closingBrace(source, cursor + 5)
      if (end < 0) { fragment.append(source.slice(cursor)); break }
      fragment.append(plainTexText(source.slice(cursor + 6, end)))
      cursor = end + 1
      continue
    }
    const image = source.slice(cursor).match(/^\\includegraphics(?:\[[^\]]*])?\{[^}]*}/)
    if (image) { cursor += image[0].length; continue }
    const spacing = source.slice(cursor).match(/^(?:\\\\|\\[,!;:]|\\ |\s)+/)
    if (spacing) {
      if (fragment.childNodes.length && cursor + spacing[0].length < source.length) fragment.append(document.createElement('br'))
      cursor += spacing[0].length
      continue
    }
    const nextText = source.indexOf('\\text{', cursor)
    const nextImage = source.indexOf('\\includegraphics', cursor)
    const candidates = [nextText, nextImage].filter(index => index >= 0)
    const end = candidates.length ? Math.min(...candidates) : source.length
    const math = source.slice(cursor, end).replace(/(?:\\\\|\\[,!;:]|\\ )+$/g, '').trim()
    if (math) fragment.append(katexSpan(math))
    cursor = end > cursor ? end : cursor + 1
  }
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
  const textWalker = document.createTreeWalker(root.value, NodeFilter.SHOW_TEXT)
  const rawTextNodes: Text[] = []
  for (let node = textWalker.nextNode(); node; node = textWalker.nextNode()) rawTextNodes.push(node as Text)
  for (const node of rawTextNodes) {
    if (!node.parentElement?.closest('.math-inline, .math-display, .katex')) renderLegacyLatex(node)
  }
  const mathSpans = Array.from(root.value.querySelectorAll<HTMLElement>('span'))
  for (const element of mathSpans) {
    if (element.dataset.katexRendered || element.closest('.katex')) continue
    const source = element.textContent?.trim() ?? ''
    const markedAsMath = element.classList.contains('math-inline') || element.classList.contains('math-display')
    if (!source || (!markedAsMath && !latexPattern.test(source))) continue
    katex.render(source, element, {
      displayMode: element.classList.contains('math-display'),
      throwOnError: false,
      trust: false,
      maxExpand: 1000,
    })
  }
  renderMathInElement(root.value, {
    delimiters: [{ left: '$$', right: '$$', display: true }, { left: '\\[', right: '\\]', display: true }, { left: '\\(', right: '\\)', display: false }],
    throwOnError: false,
    trust: false,
    maxExpand: 1000,
  })
}, { immediate: true })
</script>

<template>
  <div ref="root" class="content-block"></div>
  <dialog ref="imageDialog" class="content-image-dialog" aria-label="문제 이미지 확대" @click.self="closeImage" @close="expandedImage = undefined">
    <button type="button" aria-label="확대 이미지 닫기" @click="closeImage">닫기</button>
    <img v-if="expandedImage" :src="expandedImage.src" :alt="expandedImage.alt" />
  </dialog>
</template>
