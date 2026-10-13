<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { api, errorMessage } from '../api'
import { markSubmitted, tokenHeader } from '../sessions'
import type { Result, Review } from '../types'
import ContentBlock from '../components/ContentBlock.vue'
import { formatSolvingTime } from '@/lib/time'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'

const id = String(useRoute().params.id)
const result = ref<Result>()
const loading = ref(true)
const error = ref('')
const selectedNumber = ref<number>()
const reviewDetail = ref<HTMLElement>()
const answerOverview = ref<HTMLElement>()
const pinnedOverviewHeight = ref(0)
const overviewObserver = new ResizeObserver(([entry]) => {
  pinnedOverviewHeight.value = Math.ceil(entry?.borderBoxSize[0]?.blockSize ?? 0)
})
const sectionDefinitions = [
  { number: 1, name: '언어이해', first: 1, last: 20 },
  { number: 2, name: '자료해석', first: 21, last: 40 },
  { number: 3, name: '창의수리', first: 41, last: 60 },
  { number: 4, name: '언어추리', first: 61, last: 80 },
  { number: 5, name: '수열추리', first: 81, last: 100 },
]
const questionsByNumber = computed(() => new Map(result.value?.questions.map(question => [question.number, question]) ?? []))
const examSections = computed(() => sectionDefinitions.map(section => {
  const questions = Array.from({ length: 20 }, (_, offset) => questionsByNumber.value.get(section.first + offset))
  return {
    ...section,
    questions,
    correct: questions.filter(question => question?.correct).length,
    incorrect: questions.filter(question => question && !question.correct).length,
  }
}))
const sections = computed(() => result.value?.mode === 'PRACTICE' ? [{
  number: 1, name: result.value.title, first: 1, last: result.value.total,
  questions: result.value.questions,
  correct: result.value.questions.filter(question => question.correct).length,
  incorrect: result.value.questions.filter(question => !question.correct).length,
}] : examSections.value)
const pinned = computed(() => result.value?.mode === 'PRACTICE')
const selectedQuestion = computed(() => selectedNumber.value === undefined ? undefined : questionsByNumber.value.get(selectedNumber.value))

async function load() {
  loading.value = true
  error.value = ''
  try {
    result.value = await api<Result>(`/attempts/${id}/result`, { headers: tokenHeader(id) })
    markSubmitted(id)
  } catch (e) {
    error.value = errorMessage(e)
  } finally {
    loading.value = false
  }
}

async function selectQuestion(question: Review) {
  selectedNumber.value = question.number
  await nextTick()
  reviewDetail.value?.scrollIntoView({ block: 'start' })
  reviewDetail.value?.focus({ preventScroll: true })
}

watch(answerOverview, (element) => {
  overviewObserver.disconnect()
  if (element) overviewObserver.observe(element)
})
onMounted(load)
onBeforeUnmount(() => overviewObserver.disconnect())
</script>

<template>
  <div class="page-top"><RouterLink to="/history">← 응시기록</RouterLink><span>결과와 복습</span></div>
  <div v-if="error" class="error" role="alert">{{ error }} <Button variant="link" @click="load">다시 불러오기</Button></div>
  <p v-if="loading" class="empty" role="status">결과를 불러오고 있습니다…</p>
  <template v-else-if="result">
    <header class="page-heading result-heading"><h1>{{ result.title }}</h1><p>{{ result.mode === 'PRACTICE' ? '연습 결과를 확인하고, 틀린 문항을 선택해 풀이를 돌아보세요.' : '영역별 정답 현황을 확인하고, 틀린 문항을 선택해 풀이를 돌아보세요.' }}</p></header>
    <section class="result-summary" aria-label="채점 결과"><div><span>맞힌 문항</span><p class="score">{{ result.score }}<small> / {{ result.total }}</small></p></div><div><span>정답률</span><strong>{{ Math.round(result.score / result.total * 100) }}%</strong></div><div><span>틀리거나 미응답</span><strong>{{ result.total - result.score }}문항</strong></div></section>

    <section ref="answerOverview" class="answer-overview" :class="{ pinned }" aria-labelledby="answer-overview-heading">
      <div class="answer-overview-head">
        <h2 id="answer-overview-heading">{{ result.mode === 'PRACTICE' ? '연습 문항 결과' : '영역별 문항 결과' }}</h2>
        <div class="answer-legend" aria-label="문항 상태 범례"><span class="correct">정답</span><span class="incorrect">오답·미응답</span><span class="unavailable">정보 없음</span></div>
      </div>
      <div class="result-answer-table">
        <table aria-labelledby="answer-overview-heading">
          <colgroup><col class="result-area-column" /><col /><col class="result-count-column" /></colgroup>
          <thead><tr><th scope="col">영역</th><th scope="col">문항 번호</th><th scope="col">정오답</th></tr></thead>
          <tbody>
            <tr v-for="group in sections" :key="group.number">
              <th scope="row" class="result-area-cell">{{ group.name }}</th>
              <td><div class="result-question-grid">
                <div v-for="(question, offset) in group.questions" :key="group.first + offset" class="result-question-entry">
                  <button v-if="question && !question.correct" type="button" class="result-question-number incorrect" :class="{ selected: selectedNumber === question.number }" :aria-label="`${question.number}번 오답${question.selected.length ? '' : ', 미응답'}`" :aria-pressed="selectedNumber === question.number" @click="selectQuestion(question)">{{ question.number }}</button>
                  <button v-else-if="question" type="button" class="result-question-number correct" :class="{ selected: selectedNumber === question.number }" :aria-label="`${question.number}번 정답`" :aria-pressed="selectedNumber === question.number" @click="selectQuestion(question)">{{ question.number }}</button>
                  <span v-else class="result-question-number unavailable" :aria-label="`${group.first + offset}번 정보 없음`">{{ group.first + offset }}</span>
                  <small v-if="question" class="result-question-time" :aria-label="`${question.number}번 풀이 시간: ${formatSolvingTime(question.elapsedMillis)}`">{{ formatSolvingTime(question.elapsedMillis) }}</small>
                </div>
              </div></td>
              <td class="result-count-cell"><span class="correct">정답 {{ group.correct }}</span><span class="incorrect">오답 {{ group.incorrect }}</span></td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <section ref="reviewDetail" class="selected-review" :style="pinned ? { '--pinned-overview-height': `${pinnedOverviewHeight}px` } : undefined" tabindex="-1" aria-labelledby="review-heading">
      <div class="selected-review-head"><div><h2 id="review-heading">풀이 돌아보기</h2><p>위의 문항 번호를 선택하면 해당 문항의 문제와 해설이 표시됩니다.</p></div></div>
      <Card v-if="selectedQuestion" as="article" class="review-detail-card gap-0 py-0 shadow-none">
        <header><div><span v-if="selectedQuestion.correct" class="correct-text">정답</span><span v-else class="incorrect-text">오답</span><h3>{{ selectedQuestion.number }}번 문제</h3></div><p>내 답 {{ selectedQuestion.selected.join(', ') || '미응답' }} · 정답 {{ selectedQuestion.answers.join(', ') }}<br />풀이 시간: {{ formatSolvingTime(selectedQuestion.elapsedMillis) }}</p></header>
        <div class="review-body"><ContentBlock :block="selectedQuestion.content.passage" /><ContentBlock :block="selectedQuestion.content.question" /><ol class="review-choices"><li v-for="choice in selectedQuestion.content.choices" :key="choice.number" :value="choice.number" :class="{ 'correct-answer': selectedQuestion.answers.includes(choice.number), 'selected-answer': selectedQuestion.selected.includes(choice.number) }"><ContentBlock :block="choice.content" /></li></ol>
          <div class="explanation"><h3>해설</h3><ContentBlock v-if="selectedQuestion.explanation?.html" :block="selectedQuestion.explanation" /><p v-else>등록된 해설이 없습니다. 정답을 참고해 풀이를 복습해주세요.</p><template v-if="selectedQuestion.tips?.html"><h3>풀이 팁</h3><ContentBlock :block="selectedQuestion.tips" /></template></div></div>
      </Card>
      <div v-else class="review-empty"><p>확인할 문항 번호를 선택해주세요.</p></div>
    </section>
  </template>
</template>
