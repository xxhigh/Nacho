<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'
import DOMPurify from 'dompurify'
import katex from 'katex'
import renderMathInElement from 'katex/contrib/auto-render'
import type { Block } from '../types'

const props = defineProps<{ block?: Block }>()
const root = ref<HTMLElement>()
const latexPattern = /\\(?:d?frac|tfrac|sqrt|text|mathrm|mathbf|mathit|operatorname|Big|big|left|right|overline|underline|vec|sum|prod|lim|log|ln|sin|cos|tan|cdot|times|div|pm|mp|leq|geq|neq|approx|infty|angle)|(?:^|[^\\])[_^](?:\{|\d|[A-Za-z])/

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
    if (!/^\/api\/media\/[0-9a-f-]{36}$/.test(image.getAttribute('src') ?? '')) image.remove()
  }
  root.value.replaceChildren(fragment.content)
  const mathSpans = Array.from(root.value.querySelectorAll<HTMLElement>('span'))
  for (const element of mathSpans) {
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

<template><div ref="root" class="content-block"></div></template>
