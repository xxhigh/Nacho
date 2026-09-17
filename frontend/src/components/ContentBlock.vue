<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'
import DOMPurify from 'dompurify'
import renderMathInElement from 'katex/contrib/auto-render'
import type { Block } from '../types'

const props = defineProps<{ block?: Block }>()
const root = ref<HTMLElement>()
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
  renderMathInElement(root.value, {
    delimiters: [{ left: '$$', right: '$$', display: true }, { left: '\\[', right: '\\]', display: true }, { left: '\\(', right: '\\)', display: false }],
    throwOnError: false,
    trust: false,
    maxExpand: 1000,
  })
}, { immediate: true })
</script>

<template><div ref="root" class="content-block"></div></template>
