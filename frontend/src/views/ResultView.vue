<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { api, errorMessage } from '../api'
import { markSubmitted, tokenHeader } from '../sessions'
import type { Result } from '../types'
import ContentBlock from '../components/ContentBlock.vue'

const id = String(useRoute().params.id)
const result = ref<Result>()
const loading = ref(true)
const error = ref('')
const wrongOnly = ref(true)
const visible = computed(() => result.value?.questions.filter(q => !wrongOnly.value || !q.correct) ?? [])
async function load() {
  loading.value = true; error.value = ''
  try { result.value = await api<Result>(`/attempts/${id}/result`, { headers: tokenHeader(id) }); markSubmitted(id) }
  catch (e) { error.value = errorMessage(e) }
  finally { loading.value = false }
}
onMounted(load)
</script>

<template>
  <div class="page-top"><RouterLink to="/">← 시험 목록</RouterLink><span>결과와 복습</span></div>
  <div v-if="error" class="error" role="alert">{{ error }} <button @click="load">다시 불러오기</button><RouterLink :to="`/attempts/${id}`">시험으로 이동</RouterLink></div>
  <p v-if="loading" class="empty" role="status">결과를 불러오고 있습니다…</p>
  <template v-else-if="result">
    <header class="page-heading"><h1>수고했어요.<br />이제, 한 번 더.</h1><p>{{ result.title }}<br />틀린 문제를 돌아보며 풀이를 정리하세요.</p></header>
    <section class="result-summary" aria-label="채점 결과"><div><span>맞힌 문항</span><p class="score">{{ result.score }}<small> / {{ result.total }}</small></p></div><div><span>정답률</span><strong>{{ Math.round(result.score / result.total * 100) }}%</strong></div><div><span>틀리거나 미응답</span><strong>{{ result.total - result.score }}문항</strong></div></section>
    <section aria-labelledby="review-heading"><div class="section-heading"><h2 id="review-heading">풀이 돌아보기</h2><label class="check-label"><input v-model="wrongOnly" type="checkbox" />오답만 보기</label></div>
      <div v-if="!visible.length" class="empty"><h3>모든 문제를 맞혔습니다.</h3><p>오답만 보기를 해제하면 전체 해설을 확인할 수 있습니다.</p></div>
      <details v-for="q in visible" :key="q.id" class="review-question"><summary><span>{{ q.number }}번 문제 <span :class="q.correct ? 'correct-text' : 'incorrect-text'">{{ q.correct ? '정답' : '오답' }}</span></span><span>내 답 {{ q.selected.join(', ') || '미응답' }} · 정답 {{ q.answers.join(', ') }}</span></summary>
        <div class="review-body"><ContentBlock :block="q.content.passage" /><ContentBlock :block="q.content.question" /><ol class="review-choices"><li v-for="choice in q.content.choices" :key="choice.number" :value="choice.number" :class="{ 'correct-text': q.answers.includes(choice.number) }"><ContentBlock :block="choice.content" /></li></ol>
          <div class="explanation"><h3>해설</h3><ContentBlock v-if="q.explanation?.html" :block="q.explanation" /><p v-else>등록된 해설이 없습니다. 정답을 참고해 풀이를 복습해주세요.</p><template v-if="q.tips?.html"><h3>풀이 팁</h3><ContentBlock :block="q.tips" /></template></div></div>
      </details>
    </section>
  </template>
</template>
