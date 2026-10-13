<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { api, ApiError, errorMessage } from '../api'
import { markSubmitted, tokenHeader } from '../sessions'
import type { Attempt, Question, QuestionReview, QuestionTiming, Result, ReviewClosed } from '../types'
import ContentBlock from '../components/ContentBlock.vue'
import { formatSolvingTime } from '@/lib/time'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Progress } from '@/components/ui/progress'

const route = useRoute()
const router = useRouter()
const id = String(route.params.id)
const attempt = ref<Attempt>()
const index = ref(0)
const loading = ref(true)
const saving = ref(false)
const timingBusy = ref(false)
const questionElapsedMillis = ref(0)
const transitioning = ref(false)
const submitting = ref(false)
const error = ref('')
const remaining = ref(0)
const fontScale = ref(100)
const toolTab = ref<'memo' | 'drawing'>('memo')
const memoKey = `skct.attempt.${id}.memo`
const drawingKey = `skct.attempt.${id}.drawing`
const memo = ref((localStorage.getItem(memoKey) ?? '').replace(/[A-Z]/g, value => value.toLowerCase()).replace(/\t/g, ''))
const drawingCanvas = ref<HTMLCanvasElement>()
type CalculatorOperator = '+' | '−' | '×' | '÷'
const calculatorKeys = ['C', 'Esc', '√', '÷', '7', '8', '9', '×', '4', '5', '6', '−', '1', '2', '3', '+', '0', '.', '=']
const calculatorDisplay = ref('0')
let calculatorAccumulator: number | null = null
let calculatorOperator: CalculatorOperator | null = null
let calculatorAwaitingOperand = false
let calculatorHasError = false
const sectionDialog = ref<HTMLDialogElement>()
const submitDialog = ref<HTMLDialogElement>()
const reviewDialog = ref<HTMLDialogElement>()
const review = ref<QuestionReview>()
const reviewBusy = ref(false)
const question = computed(() => attempt.value?.questions[index.value])
const section = computed(() => attempt.value?.sections.find(item => item.number === attempt.value?.currentSection))
const sectionAnswered = computed(() => attempt.value?.questions.filter(q => q.selected.length).length ?? 0)
const sectionUnanswered = computed(() => (attempt.value?.questions.length ?? 0) - sectionAnswered.value)
const progress = computed(() => attempt.value?.totalQuestions ? Math.round(attempt.value.answeredCount / attempt.value.totalQuestions * 100) : 0)
const isPractice = computed(() => attempt.value?.mode === 'PRACTICE')
const isExamPractice = computed(() => attempt.value?.mode === 'EXAM_PRACTICE')
const canReview = computed(() => attempt.value?.mode !== 'EXAM')
const waitingForSection = computed(() => isExamPractice.value && attempt.value?.sectionStartedAt === null)
const timeLabel = computed(() => `${Math.floor(remaining.value / 60).toString().padStart(2, '0')}:${(remaining.value % 60).toString().padStart(2, '0')}`)
const isFinalSection = computed(() => isPractice.value || attempt.value?.currentSection === 5)
const localQuestionNumber = computed(() => question.value && section.value ? question.value.number - section.value.firstQuestion + 1 : index.value + 1)
let interval: ReturnType<typeof setInterval> | undefined
let serverAtLoad = 0
let performanceAtLoad = 0
let transitionCheckedForSection = 0
let questionServerAtLoad = 0
let questionPerformanceAtLoad = 0
// Server time at which the open answer review froze the timers.
let reviewPausedAt: number | undefined
let drawing = false
let drawingObserver: ResizeObserver | undefined
let drawingRestored = false
let drawingInitialized = false

function canvasContext() {
  return drawingCanvas.value?.getContext('2d') ?? undefined
}

function clearCanvasPixels() {
  const canvas = drawingCanvas.value
  const context = canvasContext()
  if (!canvas || !context) return
  context.save()
  context.setTransform(1, 0, 0, 1, 0, 0)
  context.clearRect(0, 0, canvas.width, canvas.height)
  context.restore()
}

function restoreDrawing() {
  if (drawingRestored) return
  drawingRestored = true
  const saved = localStorage.getItem(drawingKey)
  const canvas = drawingCanvas.value
  const context = canvasContext()
  if (!saved || !canvas || !context) return
  const image = new Image()
  image.onload = () => context.drawImage(image, 0, 0, canvas.clientWidth, canvas.clientHeight)
  image.src = saved
}

function resizeDrawingCanvas() {
  const canvas = drawingCanvas.value
  if (!canvas || !canvas.clientWidth || !canvas.clientHeight) return
  const snapshot = drawingInitialized ? document.createElement('canvas') : undefined
  if (snapshot) {
    snapshot.width = canvas.width
    snapshot.height = canvas.height
    snapshot.getContext('2d')?.drawImage(canvas, 0, 0)
  }
  const ratio = window.devicePixelRatio || 1
  canvas.width = Math.round(canvas.clientWidth * ratio)
  canvas.height = Math.round(canvas.clientHeight * ratio)
  const context = canvasContext()
  if (!context) return
  context.setTransform(ratio, 0, 0, ratio, 0, 0)
  context.lineCap = 'round'
  context.lineJoin = 'round'
  if (snapshot?.width && snapshot.height) {
    context.drawImage(snapshot, 0, 0, snapshot.width, snapshot.height, 0, 0, canvas.clientWidth, canvas.clientHeight)
  } else {
    restoreDrawing()
  }
  drawingInitialized = true
}

function initializeDrawingCanvas() {
  const canvas = drawingCanvas.value
  if (!canvas) return
  drawingObserver?.disconnect()
  resizeDrawingCanvas()
  drawingObserver = new ResizeObserver(resizeDrawingCanvas)
  drawingObserver.observe(canvas)
}

function drawingPoint(event: PointerEvent) {
  const rect = drawingCanvas.value?.getBoundingClientRect()
  return rect ? { x: event.clientX - rect.left, y: event.clientY - rect.top } : { x: 0, y: 0 }
}

function startDrawing(event: PointerEvent) {
  if (event.pointerType === 'mouse' && event.button !== 0) return
  const canvas = drawingCanvas.value
  const context = canvasContext()
  if (!canvas || !context) return
  context.strokeStyle = '#000000'
  context.lineWidth = 2.5
  const point = drawingPoint(event)
  context.beginPath()
  context.moveTo(point.x, point.y)
  drawing = true
  canvas.setPointerCapture(event.pointerId)
}

function draw(event: PointerEvent) {
  if (!drawing) return
  const context = canvasContext()
  if (!context) return
  const point = drawingPoint(event)
  context.lineTo(point.x, point.y)
  context.stroke()
}

function saveDrawing() {
  const canvas = drawingCanvas.value
  if (!canvas) return
  try { localStorage.setItem(drawingKey, canvas.toDataURL('image/png')) } catch { /* local drawing remains available for this tab */ }
}

function stopDrawing(event?: PointerEvent) {
  if (!drawing) return
  drawing = false
  if (event && drawingCanvas.value?.hasPointerCapture(event.pointerId)) drawingCanvas.value.releasePointerCapture(event.pointerId)
  saveDrawing()
}

function clearMemo() {
  memo.value = ''
  localStorage.removeItem(memoKey)
}

function clearDrawing() {
  drawing = false
  clearCanvasPixels()
  localStorage.removeItem(drawingKey)
}

function clearCalculator() {
  calculatorDisplay.value = '0'
  calculatorAccumulator = null
  calculatorOperator = null
  calculatorAwaitingOperand = false
  calculatorHasError = false
}

function resetQuestionTools() {
  clearMemo()
  clearDrawing()
  clearCalculator()
}

function onMemoInput(event: Event) {
  const target = event.target as HTMLTextAreaElement
  memo.value = target.value.replace(/[A-Z]/g, value => value.toLowerCase()).replace(/\t/g, '')
}

function calculatorNumber() {
  return Number(calculatorDisplay.value)
}

function formatCalculatorResult(value: number) {
  if (!Number.isFinite(value)) return '오류'
  if (Object.is(value, -0)) return '0'
  return Number.parseFloat(value.toPrecision(12)).toString()
}

function calculateValues(left: number, right: number, operator: CalculatorOperator) {
  if (operator === '+') return left + right
  if (operator === '−') return left - right
  if (operator === '×') return left * right
  return right === 0 ? Number.NaN : left / right
}

function showCalculatorResult(value: number) {
  const formatted = formatCalculatorResult(value)
  calculatorDisplay.value = formatted
  calculatorHasError = formatted === '오류'
  return !calculatorHasError
}

function inputCalculatorDigit(digit: string) {
  if (calculatorHasError) clearCalculator()
  if (calculatorAwaitingOperand || calculatorDisplay.value === '0') {
    calculatorDisplay.value = digit
    calculatorAwaitingOperand = false
  } else if (calculatorDisplay.value === '-0') {
    calculatorDisplay.value = `-${digit}`
  } else if (calculatorDisplay.value.replace(/[-.]/g, '').length < 12) {
    calculatorDisplay.value += digit
  }
}

function inputCalculatorDecimal() {
  if (calculatorHasError) clearCalculator()
  if (calculatorAwaitingOperand) {
    calculatorDisplay.value = '0.'
    calculatorAwaitingOperand = false
  } else if (!calculatorDisplay.value.includes('.')) {
    calculatorDisplay.value += '.'
  }
}

function chooseCalculatorOperator(nextOperator: CalculatorOperator) {
  if (calculatorHasError) return
  const current = calculatorNumber()
  if (calculatorAccumulator !== null && calculatorOperator && !calculatorAwaitingOperand) {
    const result = calculateValues(calculatorAccumulator, current, calculatorOperator)
    if (!showCalculatorResult(result)) return
    calculatorAccumulator = result
  } else if (!calculatorOperator) {
    calculatorAccumulator = current
  }
  calculatorOperator = nextOperator
  calculatorAwaitingOperand = true
}

function calculateCalculatorResult() {
  if (calculatorHasError || calculatorAccumulator === null || !calculatorOperator) return
  const result = calculateValues(calculatorAccumulator, calculatorNumber(), calculatorOperator)
  if (showCalculatorResult(result)) calculatorAccumulator = result
  else calculatorAccumulator = null
  calculatorOperator = null
  calculatorAwaitingOperand = true
}

function eraseCalculatorDigit() {
  if (calculatorHasError) {
    clearCalculator()
    return
  }
  const shortened = calculatorDisplay.value.slice(0, -1)
  calculatorDisplay.value = !shortened || shortened === '-' ? '0' : shortened
  calculatorAwaitingOperand = false
}

function applyCalculatorSquareRoot() {
  if (calculatorHasError) return
  const current = calculatorNumber()
  if (showCalculatorResult(current < 0 ? Number.NaN : Math.sqrt(current))) calculatorAwaitingOperand = true
}

function pressCalculatorKey(key: string) {
  if (/^\d$/.test(key)) inputCalculatorDigit(key)
  else if (key === '.') inputCalculatorDecimal()
  else if (key === 'C') clearCalculator()
  else if (key === 'Esc') eraseCalculatorDigit()
  else if (key === '√') applyCalculatorSquareRoot()
  else if (key === '=') calculateCalculatorResult()
  else if (['+', '−', '×', '÷'].includes(key)) chooseCalculatorOperator(key as CalculatorOperator)
}

function onCalculatorKeydown(event: KeyboardEvent) {
  if (review.value) return
  const target = event.target
  if (target instanceof Element && target.closest('textarea, select, [contenteditable="true"], input:not([type="radio"], [type="checkbox"])')) return
  if (event.key === 'Backspace' || event.key === 'Tab') return
  const numpadKeys: Record<string, string> = {
    NumpadAdd: '+', NumpadSubtract: '−', NumpadMultiply: '×', NumpadDivide: '÷', NumpadDecimal: '.', NumpadEnter: '=', NumpadEqual: '=',
  }
  const key = (/^Numpad\d$/.test(event.code) ? event.code.at(-1) : undefined)
    ?? numpadKeys[event.code]
    ?? (/^\d$/.test(event.key) ? event.key : undefined)
    ?? ({ '+': '+', '-': '−', '*': '×', '/': '÷', '.': '.', '=': '=', Enter: '=' }[event.key])
  if (!key) return
  event.preventDefault()
  pressCalculatorKey(key)
}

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
      resetQuestionTools()
      await router.replace(`/results/${id}`)
      return
    }
    attempt.value = data
    if (previousSection !== undefined && previousSection !== data.currentSection) {
      localStorage.removeItem(positionKey(previousSection))
      resetQuestionTools()
    }
    if (previousSection !== data.currentSection) index.value = savedPosition(data.currentSection, data.questions.length)
    else index.value = Math.max(index.value, savedPosition(data.currentSection, data.questions.length))
    const reviewIndex = data.questions.findIndex(item => item.id === data.reviewQuestionId)
    if (reviewIndex >= 0) index.value = reviewIndex
    reviewPausedAt = data.reviewOpenedAt ? Date.parse(data.reviewOpenedAt) : undefined
    if (!data.reviewQuestionId) dismissReview()
    serverAtLoad = Date.parse(data.serverTime)
    performanceAtLoad = performance.now()
    questionServerAtLoad = serverAtLoad
    questionPerformanceAtLoad = performanceAtLoad
    updateQuestionTime()
    remaining.value = data.mode === 'PRACTICE' ? 1 : data.sectionDeadlineAt === null
      ? data.sectionDurationMinutes * 60
      : Math.max(0, Math.ceil((Date.parse(data.sectionDeadlineAt) - (reviewPausedAt ?? serverAtLoad)) / 1000))
    transitionCheckedForSection = remaining.value ? 0 : data.currentSection
  } catch (e) { error.value = errorMessage(e) }
  finally { loading.value = false }
  if (attempt.value?.reviewQuestionId && !review.value) await openReview()
}

function updateQuestionTime() {
  const q = question.value
  if (q?.completedAt && q.elapsedMillis != null) {
    questionElapsedMillis.value = q.elapsedMillis
    return
  }
  let now = reviewPausedAt ?? questionServerAtLoad + performance.now() - questionPerformanceAtLoad
  if (!isPractice.value && attempt.value?.sectionDeadlineAt) now = Math.min(now, Date.parse(attempt.value.sectionDeadlineAt))
  questionElapsedMillis.value = q?.openedAt ? Math.max(0, now - Date.parse(q.openedAt) - q.pausedMillis) : 0
}

async function initializeQuestionTiming() {
  const q = question.value
  if (!q || loading.value || waitingForSection.value || timingBusy.value) return
  if (q.openedAt) { updateQuestionTime(); return }
  timingBusy.value = true
  try {
    const data = await api<QuestionTiming>(`/attempts/${id}/questions/${q.id}/start`, {
      method: 'POST', headers: tokenHeader(id),
    })
    if (question.value?.id === q.id) {
      Object.assign(question.value, data)
      questionServerAtLoad = Date.parse(data.serverTime)
      questionPerformanceAtLoad = performance.now()
      updateQuestionTime()
    }
  } catch (e) {
    error.value = errorMessage(e)
    if (e instanceof ApiError && e.status === 409) await load()
  } finally {
    timingBusy.value = false
    if (question.value?.id !== q.id) void initializeQuestionTiming()
  }
}

async function finishQuestionTiming(q: Question) {
  if (!q.selected.length || q.completedAt) return true
  timingBusy.value = true
  error.value = ''
  try {
    const data = await api<QuestionTiming>(`/attempts/${id}/questions/${q.id}/complete`, {
      method: 'POST', headers: tokenHeader(id),
    })
    Object.assign(q, data)
    updateQuestionTime()
    return true
  } catch (e) {
    error.value = errorMessage(e)
    if (e instanceof ApiError && e.status === 409) await load()
    return false
  } finally {
    timingBusy.value = false
    if (question.value?.id !== q.id) void initializeQuestionTiming()
  }
}

async function save(q: Question, selected: number[], flagged = q.flagged) {
  if (saving.value || timingBusy.value || !q.openedAt || transitioning.value || submitting.value || waitingForSection.value || (!isPractice.value && remaining.value === 0)) return
  const previous = { selected: q.selected, flagged: q.flagged }
  q.selected = selected
  q.flagged = flagged
  saving.value = true
  error.value = ''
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
  } catch (e) {
    q.selected = previous.selected
    q.flagged = previous.flagged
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

async function startSection() {
  if (!attempt.value || !waitingForSection.value || transitioning.value) return
  transitioning.value = true
  error.value = ''
  try {
    await api<void>(`/attempts/${id}/sections/${attempt.value.currentSection}/start`, {
      method: 'POST', headers: tokenHeader(id),
    })
    await load()
  } catch (e) {
    error.value = errorMessage(e)
    if (e instanceof ApiError && e.status === 409) await load()
  } finally { transitioning.value = false }
}

async function completeSection() {
  if (!attempt.value || saving.value || timingBusy.value || transitioning.value || submitting.value || waitingForSection.value) return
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
    resetQuestionTools()
    sectionDialog.value?.close()
    await load()
  } catch (e) { error.value = errorMessage(e); sectionDialog.value?.close() }
  finally { transitioning.value = false }
}

async function submit() {
  if (saving.value || timingBusy.value || transitioning.value || submitting.value) return
  submitting.value = true
  error.value = ''
  try {
    const result = await api<Result>(`/attempts/${id}/submit`, { method: 'POST', headers: tokenHeader(id) })
    if (!result.submittedAt) throw new Error('시험 종료 상태를 확인하지 못했습니다. 다시 시도해주세요.')
    remaining.value = 0
    markSubmitted(id)
    resetQuestionTools()
    submitDialog.value?.close()
    await router.replace(`/results/${id}`)
  } catch (e) { error.value = errorMessage(e); submitDialog.value?.close() }
  finally { submitting.value = false }
}

function tick() {
  updateQuestionTime()
  if (!attempt.value || attempt.value.mode === 'PRACTICE' || !attempt.value.sectionDeadlineAt) return
  const now = reviewPausedAt ?? serverAtLoad + performance.now() - performanceAtLoad
  remaining.value = Math.max(0, Math.ceil((Date.parse(attempt.value.sectionDeadlineAt) - now) / 1000))
  if (!remaining.value && transitionCheckedForSection !== attempt.value.currentSection && !saving.value && !transitioning.value) {
    transitionCheckedForSection = attempt.value.currentSection
    void load()
  }
}

function dismissReview() {
  review.value = undefined
  reviewDialog.value?.close()
}

async function openReview() {
  const q = question.value
  if (!q || reviewBusy.value) return
  reviewBusy.value = true
  error.value = ''
  try {
    const data = await api<QuestionReview>(`/attempts/${id}/questions/${q.id}/review/open`, {
      method: 'POST', headers: tokenHeader(id),
    })
    review.value = data
    reviewPausedAt = Date.parse(data.reviewOpenedAt)
    tick()
    if (!reviewDialog.value?.open) reviewDialog.value?.showModal()
  } catch (e) {
    error.value = errorMessage(e)
    if (e instanceof ApiError && e.status === 409) await load()
  } finally { reviewBusy.value = false }
}

async function closeReview() {
  const q = question.value
  if (!q || !attempt.value || reviewBusy.value) return
  reviewBusy.value = true
  error.value = ''
  try {
    const { serverTime, pausedMillis, ...timing } = await api<ReviewClosed>(`/attempts/${id}/questions/${q.id}/review/close`, {
      method: 'POST', headers: tokenHeader(id),
    })
    q.pausedMillis = pausedMillis
    Object.assign(attempt.value, timing, { reviewQuestionId: null, reviewOpenedAt: null })
    serverAtLoad = questionServerAtLoad = Date.parse(serverTime)
    performanceAtLoad = questionPerformanceAtLoad = performance.now()
    reviewPausedAt = undefined
    dismissReview()
    tick()
  } catch (e) {
    error.value = errorMessage(e)
    if (e instanceof ApiError && e.status === 409) await load()
  } finally { reviewBusy.value = false }
}

// The popup may only be dismissed with its X button, so undo any other close.
function keepReviewOpen() {
  if (review.value) reviewDialog.value?.showModal()
}

async function nextQuestion() {
  if (!attempt.value || saving.value || timingBusy.value || transitioning.value || submitting.value) return
  if (index.value < attempt.value.questions.length - 1) {
    if (question.value && !await finishQuestionTiming(question.value)) return
    resetQuestionTools()
    index.value++
    localStorage.setItem(positionKey(attempt.value.currentSection), String(index.value))
  }
  else sectionDialog.value?.showModal()
}

function changeFont(delta: number) {
  fontScale.value = Math.min(120, Math.max(90, fontScale.value + delta))
}

function beforeUnload(event: BeforeUnloadEvent) {
  if (saving.value || timingBusy.value || transitioning.value || submitting.value) { event.preventDefault(); event.returnValue = '' }
}

function onVisibility() {
  if (document.visibilityState === 'visible' && !saving.value && !timingBusy.value && !reviewBusy.value && !transitioning.value && !submitting.value) void load()
}

watch(() => [question.value?.id, loading.value], () => { void initializeQuestionTiming() }, { flush: 'post' })

watch(memo, value => value ? localStorage.setItem(memoKey, value) : localStorage.removeItem(memoKey))
watch(toolTab, tab => {
  if (tab === 'drawing') void nextTick(initializeDrawingCanvas)
})

onBeforeRouteLeave(() => (!saving.value && !timingBusy.value) || window.confirm('풀이 기록을 저장 중입니다. 저장 완료 전에 이동할까요?'))
onMounted(async () => {
  await load()
  interval = setInterval(tick, 500)
  window.addEventListener('beforeunload', beforeUnload)
  window.addEventListener('keydown', onCalculatorKeydown)
  document.addEventListener('visibilitychange', onVisibility)
  await nextTick()
  initializeDrawingCanvas()
})
onBeforeUnmount(() => {
  clearInterval(interval)
  drawingObserver?.disconnect()
  window.removeEventListener('beforeunload', beforeUnload)
  window.removeEventListener('keydown', onCalculatorKeydown)
  document.removeEventListener('visibilitychange', onVisibility)
})
</script>

<template>
  <div v-if="error" class="exam-alert" role="alert">{{ error }} <Button v-if="!attempt" variant="link" @click="load">다시 불러오기</Button><Button v-else-if="question && !question.openedAt" variant="link" :disabled="timingBusy" @click="initializeQuestionTiming">시간 측정 다시 시작</Button></div>
  <p v-if="loading && !attempt" class="exam-loading" role="status">시험을 불러오고 있습니다…</p>
  <div v-else-if="attempt" class="exam-console" :class="{ 'is-saving': saving }">
    <header class="exam-topbar">
      <div class="exam-identity"><Badge class="exam-badge">{{ isPractice ? '유형 연습' : isExamPractice ? '회차 연습' : '실전 모의고사' }}</Badge><h1>{{ attempt.title }}</h1></div>
      <div class="exam-progress" aria-label="전체 진행률">
        <span>진행률: {{ attempt.answeredCount }}/{{ attempt.totalQuestions }} 문항 ({{ progress }}%)</span>
        <Progress :model-value="progress" />
      </div>
      <div class="exam-top-actions">
        <div v-if="!isPractice" class="topbar-timer" :class="{ urgent: remaining < 300 }" role="timer" aria-label="현재 영역 남은 시간"><span>{{ attempt.currentSectionName }}</span><strong>{{ timeLabel }}</strong></div>
        <div v-else class="topbar-timer practice-untimed"><span>연습 모드</span><strong>시간 제한 없음</strong></div>
        <Button class="section-submit" :aria-label="`${attempt.currentSectionName} ${isPractice ? '연습 제출' : isFinalSection ? '시험 제출' : '영역 제출'}`" :disabled="saving || timingBusy || transitioning || submitting || waitingForSection" @click="sectionDialog?.showModal()">{{ isPractice ? '연습 제출' : isFinalSection ? '시험 제출' : '영역 제출' }}</Button>
      </div>
    </header>

    <div v-if="loading" class="section-refresh" role="status">영역을 전환하고 있습니다…</div>
    <section v-else-if="waitingForSection" class="section-start-panel" aria-labelledby="section-start-heading">
      <Badge variant="outline">{{ attempt.currentSection }} / 5 과목</Badge>
      <h2 id="section-start-heading">{{ attempt.currentSectionName }}</h2>
      <p>{{ section?.questionCount ?? 0 }}문항 · {{ attempt.sectionDurationMinutes }}분</p>
      <p>시작 버튼을 누르면 문제 풀이와 시간 측정이 시작됩니다.</p>
      <Button :disabled="transitioning" :aria-busy="transitioning" :aria-label="`${attempt.currentSectionName} 시작`" @click="startSection">{{ transitioning ? '시작 중…' : '시작' }}</Button>
    </section>
    <div v-else-if="question" class="exam-workspace">
      <Card as="section" class="exam-question-panel gap-0 py-0" aria-labelledby="question-heading" :style="{ '--question-scale': `${fontScale}%` }">
        <header class="question-panel-head">
          <div><span>{{ attempt.currentSectionName }}</span><h2 id="question-heading">문제 {{ question.number }}번</h2><small v-if="isPractice && question.sourceTitle">{{ question.sourceTitle }} · 원문 {{ question.sourceNumber }}번</small></div>
          <div class="question-time-summary">
            <span>최단 풀이 시간: {{ formatSolvingTime(question.fastestElapsedMillis) }}</span>
            <span role="timer" aria-label="이번 문제 풀이 시간">이번 풀이 시간: {{ formatSolvingTime(questionElapsedMillis) }}</span>
          </div>
          <div class="font-controls" aria-label="문제 글자 크기"><span>글자 크기</span><Button variant="outline" size="icon" :disabled="fontScale === 90" aria-label="글자 작게" @click="changeFont(-10)">−</Button><Button variant="outline" size="icon" :disabled="fontScale === 120" aria-label="글자 크게" @click="changeFont(10)">＋</Button></div>
        </header>

        <div class="question-scroll">
          <ContentBlock :block="question.content.passage" />
          <ContentBlock :block="question.content.question" />
          <fieldset class="exam-choices" :disabled="saving || timingBusy || !question.openedAt || transitioning || submitting || (!isPractice && remaining === 0)">
            <legend class="sr-only">답안 선택</legend>
            <label v-for="choice in question.content.choices" :key="choice.number" class="exam-choice" :class="{ selected: question.selected.includes(choice.number) }">
              <input :type="question.multiple ? 'checkbox' : 'radio'" :name="`question-${question.id}`" :value="choice.number" :checked="question.selected.includes(choice.number)" @change="select(choice.number)" />
              <span class="exam-choice-number">{{ choice.number }}</span><ContentBlock :block="choice.content" />
            </label>
          </fieldset>
        </div>

        <footer class="question-footer">
          <span><strong>{{ localQuestionNumber }}</strong> / {{ attempt.questions.length }} 문항</span>
          <div class="question-footer-actions">
            <Button v-if="canReview" variant="outline" class="exam-button" :disabled="saving || timingBusy || reviewBusy || !question.openedAt || transitioning || submitting" @click="openReview">정답 및 해설 보기</Button>
            <Button class="exam-button primary" :disabled="saving || timingBusy || !question.openedAt || transitioning || submitting" @click="nextQuestion">{{ index === attempt.questions.length - 1 ? (isPractice ? '연습 마치기' : '영역 마치기') : '다음 문제' }} <span aria-hidden="true">→</span></Button>
          </div>
        </footer>
      </Card>

      <aside class="exam-tools" aria-label="시험 보조 도구">
        <Card as="section" class="scratch-panel gap-0 py-0">
          <header><h2>메모장 / 그림판</h2></header>
          <div class="tool-tabs" role="tablist" aria-label="보조 도구 선택">
            <Button id="memo-tab" type="button" variant="outline" role="tab" :aria-selected="toolTab === 'memo'" aria-controls="memo-panel" @click="toolTab = 'memo'">메모장</Button>
            <Button id="drawing-tab" type="button" variant="outline" role="tab" :aria-selected="toolTab === 'drawing'" aria-controls="drawing-panel" @click="toolTab = 'drawing'">그림판</Button>
          </div>
          <div v-show="toolTab === 'memo'" id="memo-panel" class="scratch-tool" role="tabpanel" aria-labelledby="memo-tab">
            <div class="scratch-toolbar"><span>{{ memo.length.toLocaleString('ko-KR') }}자</span><Button type="button" variant="destructive" size="sm" :disabled="!memo" @click="clearMemo">초기화</Button></div>
            <textarea :value="memo" class="memo-editor" aria-label="메모 내용" placeholder="문제 풀이 메모를 입력하세요." spellcheck="false" @input="onMemoInput" @keydown.tab.prevent />
          </div>
          <div v-show="toolTab === 'drawing'" id="drawing-panel" class="scratch-tool" role="tabpanel" aria-labelledby="drawing-tab">
            <div class="scratch-toolbar">
              <span>검은색 펜</span>
              <Button type="button" variant="outline" size="sm" @click="clearDrawing">초기화</Button>
            </div>
            <canvas ref="drawingCanvas" class="drawing-canvas" aria-label="그림판 캔버스" @pointerdown.prevent="startDrawing" @pointermove.prevent="draw" @pointerup.prevent="stopDrawing" @pointercancel="stopDrawing" @lostpointercapture="stopDrawing" />
          </div>
        </Card>
        <Card as="section" class="calculator-panel gap-0 py-0" aria-label="계산기">
          <header><h2>계산기</h2></header>
          <output aria-live="polite" aria-label="계산기 결과">{{ calculatorDisplay }}</output>
          <div class="calculator-keys" aria-label="계산기 키패드">
            <button v-for="key in calculatorKeys" :key="key" type="button" :class="{ 'calculator-equals': key === '=' }" :aria-label="key === 'C' ? '계산기 전체 삭제' : key === 'Esc' ? '마지막 숫자 삭제' : key === '√' ? '제곱근' : key" @click="pressCalculatorKey(key)">{{ key }}</button>
          </div>
        </Card>
      </aside>
    </div>

    <dialog ref="sectionDialog" @cancel="event => { if (transitioning) event.preventDefault() }">
      <h2>{{ isPractice ? '연습 답안을 제출할까요?' : isFinalSection ? '시험을 제출할까요?' : `${attempt.currentSectionName} 영역을 제출할까요?` }}</h2>
      <p v-if="isPractice">{{ sectionUnanswered }}문항이 미응답 상태입니다. 제출 후에는 답안을 수정할 수 없습니다.</p>
      <p v-else>{{ sectionUnanswered }}문항이 미응답 상태입니다. 영역을 제출하면 남은 시간은 다음 영역으로 이월되지 않으며, 이전 영역으로 돌아갈 수 없습니다.</p>
      <div class="actions"><Button variant="outline" :disabled="transitioning" @click="sectionDialog?.close()">계속 풀기</Button><Button :disabled="transitioning || saving" @click="completeSection">{{ transitioning ? '영역 전환 중…' : isPractice ? '연습 제출 확인' : isFinalSection ? '시험 제출 확인' : '영역 제출' }}</Button></div>
    </dialog>

    <dialog ref="submitDialog" @cancel="event => { if (submitting) event.preventDefault() }">
      <h2>{{ isPractice ? '연습을 마칠까요?' : '최종 답안을 제출할까요?' }}</h2><p>제출 후에는 답안을 수정할 수 없습니다.</p><div class="actions"><Button variant="outline" :disabled="submitting" @click="submitDialog?.close()">계속 풀기</Button><Button :disabled="submitting || saving" @click="submit">{{ submitting ? '제출 중…' : '최종 제출' }}</Button></div>
    </dialog>

    <dialog ref="reviewDialog" class="answer-review-dialog" closedby="none" aria-labelledby="answer-review-heading" @cancel.prevent @close="keepReviewOpen">
      <header><h2 id="answer-review-heading">정답 및 해설</h2><button type="button" aria-label="정답 및 해설 닫기" :disabled="reviewBusy" @click="closeReview">✕</button></header>
      <p v-if="error" role="alert">{{ error }}</p>
      <div v-if="review" class="answer-review-body">
        <p><strong>정답: {{ review.answers.join(', ') }}</strong></p>
        <div class="explanation"><h3>해설</h3><ContentBlock v-if="review.explanation?.html" :block="review.explanation" /><p v-else>등록된 해설이 없습니다. 정답을 참고해 풀이를 복습해주세요.</p><template v-if="review.tips?.html"><h3>풀이 팁</h3><ContentBlock :block="review.tips" /></template></div>
      </div>
    </dialog>
  </div>
</template>
