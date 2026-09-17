<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api, errorMessage } from '../api'
import { remember, sessions } from '../sessions'
import type { Exam } from '../types'

const router = useRouter()
const exams = ref<Exam[]>([])
const loading = ref(true)
const busy = ref('')
const error = ref('')
const query = ref('')
const history = ref(sessions())
const visible = computed(() => exams.value.filter(exam => `${exam.title} ${exam.sourceKey}`.includes(query.value.trim())))
const total = computed(() => exams.value.reduce((sum, exam) => sum + exam.questionCount, 0))
const selected = ref<Exam>()
const dialog = ref<HTMLDialogElement>()

async function load() {
  loading.value = true; error.value = ''
  try { exams.value = await api<Exam[]>('/exams') } catch (e) { error.value = errorMessage(e) }
  finally { loading.value = false }
}
function select(exam: Exam) { selected.value = exam; dialog.value?.showModal() }
async function start() {
  if (!selected.value || busy.value) return
  busy.value = selected.value.id; error.value = ''
  try {
    const started = await api<{ id: string; token: string }>(`/exams/${selected.value.id}/attempts`, { method: 'POST' })
    remember({ ...started, title: selected.value.title, createdAt: new Date().toISOString(), submitted: false })
    dialog.value?.close()
    await router.push(`/attempts/${started.id}`)
  } catch (e) { error.value = errorMessage(e); dialog.value?.close() }
  finally { busy.value = '' }
}
onMounted(load)
</script>

<template>
  <div class="page-top"><span>나의 학습 공간</span><span class="quiet">회차별 모의고사</span></div>
  <header class="page-heading">
    <h1>오늘의 연습을<br /><span class="accent-text">시작해볼까요.</span></h1>
    <p>문제를 풀고, 놓친 이유를 확인하세요.<br />작은 복습이 다음 시험의 차이를 만듭니다.</p>
  </header>
  <section v-if="history.length" class="recent" aria-labelledby="recent-heading">
    <h2 id="recent-heading">최근 응시</h2>
    <div class="history-list">
      <RouterLink v-for="item in history.slice(0, 4)" :key="item.id" :to="`/${item.submitted ? 'results' : 'attempts'}/${item.id}`" class="history-item">
        <span>{{ item.title }}</span><span>{{ item.submitted ? '결과 보기' : '이어서 풀기' }} →</span>
      </RouterLink>
    </div>
    <p class="helper">이 브라우저에서 시작한 시험입니다. 창을 닫아도 시험 시간은 계속 흐릅니다.</p>
  </section>
  <section aria-labelledby="exams-heading">
    <div class="section-heading"><div><h2 id="exams-heading">모의고사 보관함</h2><p v-if="!loading">{{ exams.length }}개 회차 · 출제 가능한 {{ total.toLocaleString('ko-KR') }}문항</p></div>
      <label class="search">회차 검색<input v-model="query" type="search" placeholder="예: 2026 상반기" /></label>
    </div>
    <div v-if="error" class="error" role="alert">{{ error }} <button @click="load">다시 불러오기</button></div>
    <p v-if="loading" class="empty" role="status">시험 목록을 불러오고 있습니다…</p>
    <div v-else-if="!exams.length && !error" class="empty"><h3>등록된 시험이 없습니다.</h3><p>문항 관리에서 준비한 시험 데이터를 가져오세요.</p><RouterLink to="/admin" class="button">문항 관리</RouterLink></div>
    <p v-else-if="!visible.length && !error" class="empty">검색한 회차가 없습니다. 연도나 회차를 바꿔보세요.</p>
    <div v-else class="exam-list">
      <article v-for="exam in visible" :key="exam.id" class="exam-row">
        <div class="exam-year" aria-hidden="true">{{ exam.sourceKey.slice(0, 4) }}</div>
        <div class="exam-info"><h3>{{ exam.title }}</h3><p>{{ exam.questionCount }}문항 <span>·</span> {{ exam.durationMinutes }}분
          <span v-if="exam.reviewCount" class="review-note">· 검수 중 {{ exam.reviewCount }}문항 제외</span></p></div>
        <button class="button" :disabled="exam.questionCount === 0 || !!busy" @click="select(exam)">{{ exam.questionCount ? '시험 시작' : '검수 중' }} <span aria-hidden="true">↗</span></button>
      </article>
    </div>
  </section>
  <aside class="study-note"><span class="note-symbol" aria-hidden="true">↳</span><div><h2>정답보다 중요한 건, 틀린 이유.</h2><p>제출 후 정답과 해설을 확인할 수 있습니다. 헷갈리는 문제에는 검토 표시를 남겨보세요.</p></div></aside>
  <dialog ref="dialog" @click="e => { if (e.target === dialog && !busy) dialog?.close() }" @cancel="e => { if (busy) e.preventDefault() }">
    <template v-if="selected"><h2>{{ selected.title }}</h2><p>{{ selected.questionCount }}문항 · {{ selected.durationMinutes }}분</p><p>시작하면 시간이 흐릅니다. 답안은 자동 저장되며, 제출 후에는 수정할 수 없습니다.</p>
      <div class="actions"><button :disabled="!!busy" @click="dialog?.close()">돌아가기</button><button class="button primary" :disabled="!!busy" :aria-busy="!!busy" @click="start">{{ busy ? '시작 중…' : '응시 시작' }}</button></div></template>
  </dialog>
</template>
