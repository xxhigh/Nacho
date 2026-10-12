<script setup lang="ts">
import { computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import DOMPurify from 'dompurify'
import { Marked } from 'marked'
import { TIP_SUBJECTS, tipSubject } from '@/tip-subjects'
import { tipsFor } from '@/tips'

const route = useRoute()
// 화면 제목이 h1이므로 문서의 제목 단계를 하나씩 내립니다. (# → h2, ## → h3 …)
const markdown = new Marked({
  gfm: true,
  breaks: true,
  // 풀이법은 부정 기호(~A)와 범위(60~90초)에 물결표를 쓰므로 취소선 문법을 끕니다.
  tokenizer: {
    del() {
      return undefined
    },
  },
  renderer: {
    heading({ tokens, depth }) {
      const level = Math.min(depth + 1, 6)
      return `<h${level}>${this.parser.parseInline(tokens)}</h${level}>\n`
    },
  },
})
// 라우터 가드가 과목 키를 검증하므로 여기서는 첫 과목으로만 대비합니다.
const subject = computed(() => tipSubject(route.params.subject) ?? TIP_SUBJECTS[0]!)
const documents = computed(() => tipsFor(subject.value.key))
const html = computed(() => {
  // 과목에 문서가 여럿이면 순번 순서대로 이어 한 문서처럼 보여줍니다. (운영 문서는 과목당 하나로 정리합니다.)
  const source = documents.value.map(document => document.markdown).join('\n\n---\n\n')
  const rendered = markdown.parse(source, { async: false }) as string
  return DOMPurify.sanitize(rendered, {
    USE_PROFILES: { html: true },
    FORBID_TAGS: ['style', 'iframe', 'form', 'input', 'button', 'img', 'video', 'audio', 'script'],
    FORBID_ATTR: ['style', 'srcset', 'onclick'],
  })
})

watch(() => subject.value.key, () => window.scrollTo({ top: 0 }))
</script>

<template>
  <section class="tips-library" aria-labelledby="tips-heading">
    <header class="tips-library-head">
      <div><h1 id="tips-heading">{{ subject.name }} 풀이 Tip</h1><p>시간 배분 원칙과 유형별 빠른 풀이법입니다. 연습 전에 한 번, 틀린 유형이 생기면 다시 봅니다.</p></div>
    </header>
    <article class="tips-document" :aria-label="`${subject.name} 풀이 Tip 문서`">
      <p v-if="!documents.length" class="empty" role="status">{{ subject.name }} 풀이 Tip은 아직 준비 중입니다.</p>
      <!-- marked 출력은 DOMPurify로 정화한 뒤 넣습니다. -->
      <div v-else class="tips-content" v-html="html"></div>
    </article>
  </section>
</template>
