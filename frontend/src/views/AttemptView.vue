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
const transitioning = ref(false)
const submitting = ref(false)
const error = ref('')
const status = ref('선택한 답안은 자동 저장됩니다.')
const remaining = ref(0)
const fontScale = ref(100)
const toolTab = ref<'memo' | 'drawing'>('memo')
const sectionDialog = ref<HTMLDialogElement>()
const submitDialog = ref<HTMLDialogElement>()
const question = computed(() => attempt.value?.questions[index.value])
const section = computed(() => attempt.value?.sections.find(item => item.number === attempt.value?.currentSection))
const sectionAnswered = computed(() => attempt.value?.questions.filter(q => q.selected.length).length ?? 0)
const sectionUnanswered = computed(() => (attempt.value?.questions.length ?? 0) - sectionAnswered.value)
const progress = computed(() => attempt.value?.totalQuestions ? Math.round(attempt.value.answeredCount / attempt.value.totalQuestions * 100) : 0)
const timeLabel = computed(() => `${Math.floor(remaining.value / 60).toString().padStart(2, '0')}:${(remaining.value % 60).toString().padStart(2, '0')}`)
const isFinalSection = computed(() => attempt.value?.currentSection === 5)
const localQuestionNumber = computed(() => question.value && section.value ? question.value.number - section.value.firstQuestion + 1 : index.value + 1)
let interval: ReturnType<typeof setInterval> | undefined
let serverAtLoad = 0
let performanceAtLoad = 0
let transitionCheckedForSection = 0

function positionKey(sectionNumber: number) {
  return `skct.attempt.${id}.section.${sectionNumber}.position`
}

function savedPosition(sectionNumber: number, questionCount: number) {
  const stored = Number.parseInt(localStorage.getItem(positionKey(sectionNumber)) ?? '0', 10)
  return Number.isFinite(stored) ? Math.min(Math.max(stored, 0), Math.max(questionCount - 1, 0)) : 0
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const previousSection = attempt.value?.currentSection
    const data = await api<Attempt>(`/attempts/${id}`, { headers: tokenHeader(id) })
    if (data.submittedAt) {
      markSubmitted(id)
      await router.replace(`/results/${id}`)
      return
    }
    attempt.value = data
    if (previousSection !== undefined && previousSection !== data.currentSection) localStorage.removeItem(positionKey(previousSection))
    if (previousSection !== data.currentSection) index.value = savedPosition(data.currentSection, data.questions.length)
    else index.value = Math.max(index.value, savedPosition(data.currentSection, data.questions.length))
    serverAtLoad = Date.parse(data.serverTime)
    performanceAtLoad = performance.now()
    remaining.value = Math.max(0, Math.ceil((Date.parse(data.sectionDeadlineAt) - serverAtLoad) / 1000))
    transitionCheckedForSection = remaining.value ? 0 : data.currentSection
  } catch (e) { error.value = errorMessage(e) }
  finally { loading.value = false }
}

async function save(q: Question, selected: number[], flagged = q.flagged) {
  if (saving.value || transitioning.value || submitting.value || remaining.value === 0) return
  const previous = { selected: q.selected, flagged: q.flagged }
  q.selected = selected
  q.flagged = flagged
  saving.value = true
  error.value = ''
  status.value = '답안 저장 중…'
  try {
    await api<void>(`/attempts/${id}/answers/${q.id}`, {
      method: 'PUT', headers: tokenHeader(id), body: JSON.stringify({ selected, flagged }),
    })
    if (attempt.value) {
      const delta = Number(!previous.selected.length && selected.length) - Number(previous.selected.length && !selected.length)
      attempt.value.answeredCount += delta
      const activeSection = attempt.value.sections.find(item => item.number === attempt.value?.currentSection)
      if (activeSection) activeSection.answeredCount += delta
    }
    status.value = '답안이 저장되었습니다.'
  } catch (e) {
    q.selected = previous.selected
    q.flagged = previous.flagged
    status.value = '저장하지 못했습니다. 답안을 다시 선택해주세요.'
    error.value = errorMessage(e)
    if (e instanceof ApiError && e.status === 409) await load()
  } finally { saving.value = false }
}

function selectedFor(q: Question, number: number) {
  return q.multiple
    ? q.selected.includes(number) ? q.selected.filter(value => value !== number) : [...q.selected, number]
    : [number]
}

function select(number: number) {
  if (question.value) void save(question.value, selectedFor(question.value, number))
}

async function completeSection() {
  if (!attempt.value || saving.value || transitioning.value || submitting.value) return
  if (isFinalSection.value) {
    sectionDialog.value?.close()
    submitDialog.value?.showModal()
    return
  }
  transitioning.value = true
  error.value = ''
  try {
    await api<void>(`/attempts/${id}/sections/${attempt.value.currentSection}/complete`, {
      method: 'POST', headers: tokenHeader(id),
    })
    localStorage.removeItem(positionKey(attempt.value.currentSection))
    sectionDialog.value?.close()
    await load()
    status.value = `${attempt.value?.currentSectionName ?? '다음'} 영역이 시작되었습니다.`
  } catch (e) { error.value = errorMessage(e); sectionDialog.value?.close() }
  finally { transitioning.value = false }
}

async function submit() {
  if (saving.value || transitioning.value || submitting.value) return
  submitting.value = true
  error.value = ''
  try {
    await api(`/attempts/${id}/submit`, { method: 'POST', headers: tokenHeader(id) })
    markSubmitted(id)
    submitDialog.value?.close()
    await router.replace(`/results/${id}`)
  } catch (e) { error.value = errorMessage(e); submitDialog.value?.close() }
  finally { submitting.value = false }
}

function tick() {
  if (!attempt.value) return
  const elapsed = performance.now() - performanceAtLoad
  remaining.value = Math.max(0, Math.ceil((Date.parse(attempt.value.sectionDeadlineAt) - serverAtLoad - elapsed) / 1000))
  if (!remaining.value && transitionCheckedForSection !== attempt.value.currentSection && !saving.value && !transitioning.value) {
    transitionCheckedForSection = attempt.value.currentSection
    void load()
  }
}

function nextQuestion() {
  if (!attempt.value) return
  if (index.value < attempt.value.questions.length - 1) {
    index.value++
    localStorage.setItem(positionKey(attempt.value.currentSection), String(index.value))
  }
  else sectionDialog.value?.showModal()
}

function changeFont(delta: number) {
  fontScale.value = Math.min(120, Math.max(90, fontScale.value + delta))
}

function beforeUnload(event: BeforeUnloadEvent) {
  if (saving.value || transitioning.value || submitting.value) { event.preventDefault(); event.returnValue = '' }
}

function onVisibility() {
  if (document.visibilityState === 'visible' && !saving.value && !transitioning.value && !submitting.value) void load()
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
  <div v-if="error" class="exam-alert" role="alert">{{ error }} <button v-if="!attempt" @click="load">다시 불러오기</button></div>
  <p v-if="loading && !attempt" class="exam-loading" role="status">시험을 불러오고 있습니다…</p>
  <div v-else-if="attempt" class="exam-console">
    <header class="exam-topbar">
      <div class="exam-identity"><span class="exam-badge">ONLINE EXAM</span><h1>{{ attempt.title }}</h1></div>
      <div class="exam-progress" aria-label="전체 진행률">
        <span>진행률: {{ attempt.answeredCount }}/{{ attempt.totalQuestions }} 문항 ({{ progress }}%)</span>
        <progress :value="attempt.answeredCount" :max="attempt.totalQuestions"></progress>
      </div>
      <div class="exam-top-actions">
        <div class="topbar-timer" :class="{ urgent: remaining < 300 }" role="timer" aria-label="현재 영역 남은 시간"><span>{{ attempt.currentSectionName }}</span><strong>{{ timeLabel }}</strong></div>
        <button class="section-submit" :aria-label="`${attempt.currentSectionName} ${isFinalSection ? '시험 제출' : '영역 제출'}`" :disabled="saving || transitioning || submitting" @click="sectionDialog?.showModal()">{{ isFinalSection ? '시험 제출' : '영역 제출' }}</button>
      </div>
    </header>

    <div v-if="loading" class="section-refresh" role="status">영역을 전환하고 있습니다…</div>
    <div v-else-if="question" class="exam-workspace">
      <section class="exam-question-panel" aria-labelledby="question-heading" :style="{ '--question-scale': `${fontScale}%` }">
        <header class="question-panel-head">
          <div><span>{{ attempt.currentSectionName }}</span><h2 id="question-heading">문제 {{ question.number }}번</h2></div>
          <div class="font-controls" aria-label="문제 글자 크기"><span>글자 크기</span><button :disabled="fontScale === 90" aria-label="글자 작게" @click="changeFont(-10)">−</button><button :disabled="fontScale === 120" aria-label="글자 크게" @click="changeFont(10)">＋</button></div>
        </header>

        <div class="question-scroll">
          <ContentBlock :block="question.content.passage" />
          <ContentBlock :block="question.content.question" />
          <fieldset class="exam-choices" :disabled="saving || transitioning || submitting || remaining === 0">
            <legend class="sr-only">답안 선택</legend>
            <label v-for="choice in question.content.choices" :key="choice.number" class="exam-choice" :class="{ selected: question.selected.includes(choice.number) }">
              <input :type="question.multiple ? 'checkbox' : 'radio'" :name="`question-${question.id}`" :value="choice.number" :checked="question.selected.includes(choice.number)" @change="select(choice.number)" />
              <span class="exam-choice-number">{{ choice.number }}</span><ContentBlock :block="choice.content" />
            </label>
          </fieldset>
          <div class="question-meta"><button :aria-pressed="question.flagged" :disabled="saving || transitioning" @click="save(question, question.selected, !question.flagged)">{{ question.flagged ? '검토 표시 해제' : '검토 문항 표시' }}</button><span role="status">{{ status }}</span></div>
        </div>

        <footer class="question-footer">
          <span><strong>{{ localQuestionNumber }}</strong> / {{ attempt.questions.length }} 문항</span>
          <button class="exam-button primary" :disabled="saving || transitioning" @click="nextQuestion">{{ index === attempt.questions.length - 1 ? '영역 마치기' : '다음 문제' }} <span aria-hidden="true">→</span></button>
        </footer>
      </section>

      <aside class="exam-tools" aria-label="시험 보조 도구">
        <section class="scratch-panel">
          <header><h2>메모장 / 그림판</h2><span>기능 준비 중</span></header>
          <div class="tool-tabs" role="tablist" aria-label="보조 도구 선택"><button role="tab" :aria-selected="toolTab === 'memo'" @click="toolTab = 'memo'">메모장</button><button role="tab" :aria-selected="toolTab === 'drawing'" @click="toolTab = 'drawing'">그림판</button></div>
          <div class="scratch-placeholder" role="tabpanel"><p v-if="toolTab === 'memo'">문제 풀이 메모 기능은 추후 제공됩니다.</p><p v-else>자유롭게 그리는 그림판 기능은 추후 제공됩니다.</p></div>
        </section>
        <section class="calculator-panel" aria-label="보조 계산기">
          <header><h2>보조 계산기</h2><span>기능 준비 중</span></header>
          <output>0</output>
          <div class="calculator-keys" aria-hidden="true">
            <button v-for="key in ['C', '±', '÷', '×', '7', '8', '9', '−', '4', '5', '6', '+', '1', '2', '3', '=', '0', '.']" :key="key" type="button" tabindex="-1">{{ key }}</button>
          </div>
        </section>
      </aside>
    </div>

    <dialog ref="sectionDialog" @cancel="event => { if (transitioning) event.preventDefault() }">
      <h2>{{ isFinalSection ? '시험을 제출할까요?' : `${attempt.currentSectionName} 영역을 제출할까요?` }}</h2>
      <p>{{ sectionUnanswered }}문항이 미응답 상태입니다. 영역을 제출하면 남은 시간은 다음 영역으로 이월되지 않으며, 이전 영역으로 돌아갈 수 없습니다.</p>
      <div class="actions"><button :disabled="transitioning" @click="sectionDialog?.close()">계속 풀기</button><button class="button primary" :disabled="transitioning || saving" @click="completeSection">{{ transitioning ? '영역 전환 중…' : isFinalSection ? '시험 제출 확인' : '영역 제출' }}</button></div>
    </dialog>

    <dialog ref="submitDialog" @cancel="event => { if (submitting) event.preventDefault() }">
      <h2>최종 답안을 제출할까요?</h2><p>제출 후에는 모든 영역의 답안을 수정할 수 없습니다.</p><div class="actions"><button :disabled="submitting" @click="submitDialog?.close()">계속 풀기</button><button class="button primary" :disabled="submitting || saving" @click="submit">{{ submitting ? '제출 중…' : '최종 제출' }}</button></div>
    </dialog>
  </div>
</template>
