<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { api, ApiError, errorMessage } from '../api'
import { markSubmitted, tokenHeader } from '../sessions'
import type { Attempt, Question } from '../types'
import ContentBlock from '../components/ContentBlock.vue'

const route = useRoute()
const router = useRouter()
const id = String(route.params.id)
const attempt = ref<Attempt>()
const index = ref(0)
const loading = ref(true)
const saving = ref(false)
const submitting = ref(false)
const error = ref('')
const status = ref('답안을 선택하면 자동 저장됩니다.')
const remaining = ref(0)
const deadlineReached = ref(false)
const confirm = ref<HTMLDialogElement>()
const question = computed(() => attempt.value?.questions[index.value])
const answered = computed(() => attempt.value?.questions.filter(q => q.selected.length).length ?? 0)
const timeLabel = computed(() => `${Math.floor(remaining.value / 60).toString().padStart(2, '0')}:${(remaining.value % 60).toString().padStart(2, '0')}`)
let interval: ReturnType<typeof setInterval> | undefined
let serverAtLoad = 0
let performanceAtLoad = 0
let automaticSubmitAttempted = false

async function load() {
  loading.value = true; error.value = ''
  try {
    const data = await api<Attempt>(`/attempts/${id}`, { headers: tokenHeader(id) })
    if (data.submittedAt) {
      markSubmitted(id)
      await router.replace(`/results/${id}`)
      return
    }
    attempt.value = data
    serverAtLoad = Date.parse(data.serverTime)
    performanceAtLoad = performance.now()
    remaining.value = Math.max(0, Math.ceil((Date.parse(data.deadlineAt) - serverAtLoad) / 1000))
    deadlineReached.value = remaining.value === 0
  } catch (e) { error.value = errorMessage(e) }
  finally { loading.value = false }
}

async function save(q: Question, selected: number[], flagged = q.flagged) {
  if (saving.value || submitting.value || deadlineReached.value) return
  const previous = { selected: q.selected, flagged: q.flagged }
  q.selected = selected; q.flagged = flagged
  saving.value = true; error.value = ''; status.value = '답안 저장 중…'
  try {
    await api<void>(`/attempts/${id}/answers/${q.id}`, {
      method: 'PUT', headers: tokenHeader(id), body: JSON.stringify({ selected, flagged }),
    })
    status.value = '답안이 저장되었습니다.'
  } catch (e) {
    q.selected = previous.selected; q.flagged = previous.flagged
    status.value = '저장하지 못했습니다. 답안을 다시 선택해주세요.'
    error.value = errorMessage(e)
    if (e instanceof ApiError && e.status === 409) await load()
  } finally { saving.value = false }
}

function select(n: number) {
  const q = question.value
  if (!q) return
  const selected = q.multiple ? q.selected.includes(n) ? q.selected.filter(v => v !== n) : [...q.selected, n] : [n]
  void save(q, selected)
}

async function submit() {
  if (saving.value || submitting.value) return
  submitting.value = true; error.value = ''
  try {
    await api(`/attempts/${id}/submit`, { method: 'POST', headers: tokenHeader(id) })
    markSubmitted(id)
    confirm.value?.close()
    await router.replace(`/results/${id}`)
  } catch (e) { error.value = errorMessage(e); confirm.value?.close() }
  finally { submitting.value = false }
}

function tick() {
  if (!attempt.value) return
  const elapsed = performance.now() - performanceAtLoad
  remaining.value = Math.max(0, Math.ceil((Date.parse(attempt.value.deadlineAt) - serverAtLoad - elapsed) / 1000))
  if (!remaining.value) {
    deadlineReached.value = true
    if (!automaticSubmitAttempted && !saving.value) { automaticSubmitAttempted = true; void submit() }
  }
}

function beforeUnload(event: BeforeUnloadEvent) {
  if (saving.value || submitting.value) { event.preventDefault(); event.returnValue = '' }
}
function onVisibility() {
  if (document.visibilityState === 'visible' && !saving.value && !submitting.value) void load()
}
onBeforeRouteLeave(() => !saving.value || window.confirm('답안을 저장 중입니다. 저장 완료 전에 이동할까요?'))
onMounted(async () => {
  await load()
  interval = setInterval(tick, 500)
  window.addEventListener('beforeunload', beforeUnload)
  document.addEventListener('visibilitychange', onVisibility)
})
onBeforeUnmount(() => {
  clearInterval(interval)
  window.removeEventListener('beforeunload', beforeUnload)
  document.removeEventListener('visibilitychange', onVisibility)
})
</script>

<template>
  <div class="page-top"><RouterLink to="/">← 시험 목록</RouterLink><span>모의고사 응시</span></div>
  <div v-if="error" class="error" role="alert">{{ error }} <button v-if="!attempt" @click="load">다시 불러오기</button></div>
  <p v-if="loading" class="empty" role="status">시험을 불러오고 있습니다…</p>
  <template v-else-if="attempt && question">
    <header class="exam-heading"><div><h1>{{ attempt.title }}</h1><p>문항 {{ index + 1 }} / {{ attempt.questions.length }}</p></div>
      <div class="timer" :class="{ urgent: remaining < 300 }" role="timer" aria-label="남은 시험 시간"><span>남은 시간</span><strong>{{ timeLabel }}</strong></div>
    </header>
    <div v-if="deadlineReached" class="error" role="alert">시험 시간이 종료되었습니다. 저장된 답안으로 제출합니다. <button :disabled="submitting" @click="submit">제출 재시도</button></div>
    <div class="exam-layout">
      <section class="question-sheet" aria-labelledby="question-heading">
        <div class="question-toolbar"><h2 id="question-heading">문제 {{ question.number }}</h2>
          <button :aria-pressed="question.flagged" :disabled="saving || submitting || deadlineReached" @click="save(question, question.selected, !question.flagged)">{{ question.flagged ? '◆ 검토 표시됨' : '◇ 나중에 검토' }}</button></div>
        <ContentBlock :block="question.content.passage" />
        <ContentBlock :block="question.content.question" />
        <fieldset class="choices" :disabled="saving || submitting || deadlineReached">
          <legend>{{ question.multiple ? '정답을 모두 선택하세요.' : '정답을 선택하세요.' }}</legend>
          <label v-for="choice in question.content.choices" :key="choice.number" class="choice" :class="{ selected: question.selected.includes(choice.number) }">
            <input :type="question.multiple ? 'checkbox' : 'radio'" :name="`question-${question.id}`" :value="choice.number" :checked="question.selected.includes(choice.number)" @change="select(choice.number)" />
            <span class="choice-number">{{ choice.number }}</span><ContentBlock :block="choice.content" />
          </label>
        </fieldset>
        <div class="save-status" role="status">{{ status }} <button v-if="question.selected.length" :disabled="saving || submitting || deadlineReached" @click="save(question, [])">선택 해제</button></div>
        <div class="question-navigation"><button class="button" :disabled="index === 0 || saving" @click="index--">← 이전 문제</button><button class="button" :disabled="index === attempt.questions.length - 1 || saving" @click="index++">다음 문제 →</button></div>
      </section>
      <aside class="answer-sheet" aria-label="문항 이동 및 제출">
        <h2>답안 현황</h2><p><strong>{{ answered }}</strong> / {{ attempt.questions.length }}문항 응답</p>
        <progress :value="answered" :max="attempt.questions.length" aria-label="응답한 문항 수"></progress>
        <div class="question-grid">
          <button v-for="(q, i) in attempt.questions" :key="q.id" :class="{ current: index === i, answered: q.selected.length, flagged: q.flagged }" :disabled="saving" :aria-current="index === i ? 'step' : undefined" :aria-label="`${q.number}번 ${q.selected.length ? '응답 완료' : '미응답'}${q.flagged ? ', 검토 표시' : ''}`" @click="index = i">{{ q.number }}<span v-if="q.flagged" class="flag-dot" aria-hidden="true">◆</span></button>
        </div>
        <p class="helper">채움: 응답 완료 · ◆: 검토 표시</p>
        <button class="button primary full-width" :disabled="saving || submitting" :aria-busy="submitting" @click="deadlineReached ? submit() : confirm?.showModal()">{{ submitting ? '제출 중…' : '답안 제출' }}</button>
      </aside>
    </div>
    <dialog ref="confirm" @cancel="e => { if (submitting) e.preventDefault() }"><h2>답안을 제출할까요?</h2><p>{{ attempt.questions.length - answered }}문항이 미응답 상태입니다. 제출하면 답안을 수정할 수 없습니다.</p><div class="actions"><button :disabled="submitting" @click="confirm?.close()">계속 풀기</button><button class="button primary" :disabled="submitting || saving" @click="submit">{{ submitting ? '제출 중…' : '최종 제출' }}</button></div></dialog>
  </template>
</template>
