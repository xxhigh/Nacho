<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api, errorMessage } from '../api'
import { remember } from '../sessions'
import type { Exam } from '../types'
import { currentUser, isAdministrator } from '@/auth'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { ArrowUpRight, FileText } from '@lucide/vue'
import { TooltipContent, TooltipProvider, TooltipRoot, TooltipTrigger } from 'reka-ui'

const router = useRouter()
const exams = ref<Exam[]>([])
const loading = ref(true)
const busy = ref('')
const error = ref('')
const query = ref('')
const visible = computed(() => exams.value.filter(exam => `${exam.title} ${exam.sourceKey}`.includes(query.value.trim())))
const total = computed(() => exams.value.reduce((sum, exam) => sum + exam.questionCount, 0))
const selected = ref<Exam>()
const mode = ref<'EXAM' | 'EXAM_PRACTICE'>('EXAM')
const modes = [
  { value: 'EXAM', label: '모의', description: '실제 시험처럼 시작과 동시에 시간이 흐르며, 다음 과목도 자동으로 시작됩니다.' },
  { value: 'EXAM_PRACTICE', label: '연습', description: '시험 시작 후 과목별 시작 버튼을 눌러야 진행됩니다. 시작 전까지 시간이 흐르지 않습니다.' },
] as const
const dialog = ref<HTMLDialogElement>()
const showAdminNavigation = ref(false)

async function load() {
  loading.value = true; error.value = ''
  try { exams.value = await api<Exam[]>('/exams') } catch (e) { error.value = errorMessage(e) }
  finally { loading.value = false }
}
function select(exam: Exam) { selected.value = exam; mode.value = 'EXAM'; dialog.value?.showModal() }
async function start() {
  if (!selected.value || busy.value) return
  busy.value = selected.value.id; error.value = ''
  try {
    const user = await currentUser()
    if (!user) throw new Error('로그인이 필요합니다.')
    const started = await api<{ id: string; token: string }>(`/exams/${selected.value.id}/attempts`, { method: 'POST', body: JSON.stringify({ mode: mode.value }) })
    remember({ ...started, title: selected.value.title, createdAt: new Date().toISOString(), submitted: false, ownerId: user.id })
    dialog.value?.close()
    await router.push(`/attempts/${started.id}`)
  } catch (e) { error.value = errorMessage(e); dialog.value?.close() }
  finally { busy.value = '' }
}
onMounted(() => {
  void load()
  void currentUser().then(user => { showAdminNavigation.value = isAdministrator(user) })
})
</script>

<template>
  <section class="exam-library" aria-labelledby="exams-heading">
    <div class="exam-library-head">
      <div><h2 id="exams-heading">모의고사 보관함</h2><p v-if="!loading">{{ exams.length }}개 회차 · 출제 가능한 {{ total.toLocaleString('ko-KR') }}문항</p></div>
      <label class="search"><span>회차 검색</span><Input v-model="query" type="search" placeholder="예: 2026 상반기" /></label>
    </div>
    <div v-if="error" class="error" role="alert">{{ error }} <Button variant="link" @click="load">다시 불러오기</Button></div>
    <p v-if="loading" class="empty exam-library-empty" role="status">시험 목록을 불러오고 있습니다…</p>
    <div v-else-if="!exams.length && !error" class="empty exam-library-empty"><h3>등록된 시험이 없습니다.</h3><p>{{ showAdminNavigation ? '문항 관리에서 준비한 시험 데이터를 가져오세요.' : '응시 가능한 시험이 등록될 때까지 기다려주세요.' }}</p><RouterLink v-if="showAdminNavigation" to="/admin" class="button">문항 관리</RouterLink></div>
    <p v-else-if="!visible.length && !error" class="empty exam-library-empty">검색한 회차가 없습니다. 연도나 회차를 바꿔보세요.</p>
    <div v-else class="exam-list">
      <article v-for="exam in visible" :key="exam.id" class="exam-row">
        <span class="exam-row-icon" aria-hidden="true"><FileText :size="17" :stroke-width="1.7" /></span>
        <div class="exam-info">
          <h3>{{ exam.title }}</h3>
          <p>{{ exam.questionCount }}문항 · 5개 영역 · 영역별 15분 <Badge v-if="exam.reviewCount" variant="outline" class="review-note">검수 중 {{ exam.reviewCount }}문항 제외</Badge></p>
        </div>
        <div class="exam-duration"><strong>75분</strong><span>총 시험 시간</span></div>
        <Button size="sm" :disabled="exam.questionCount === 0 || !!busy" @click="select(exam)">{{ exam.questionCount ? '시험 시작' : '검수 중' }} <ArrowUpRight :size="14" aria-hidden="true" /></Button>
      </article>
    </div>
  </section>
  <dialog ref="dialog" @click="e => { if (e.target === dialog && !busy) dialog?.close() }" @cancel="e => { if (busy) e.preventDefault() }">
    <template v-if="selected"><h2>{{ selected.title }}</h2><p>{{ selected.questionCount }}문항 · 5개 영역 · 영역별 15분</p><div class="exam-mode-selection" role="group" aria-label="문제 풀이 방식">
        <TooltipProvider :delay-duration="200" disable-hoverable-content>
          <TooltipRoot v-for="option in modes" :key="option.value">
            <TooltipTrigger as-child>
              <Button :variant="mode === option.value ? 'default' : 'outline'" :aria-pressed="mode === option.value" :disabled="!!busy" @click="mode = option.value">{{ option.label }}</Button>
            </TooltipTrigger>
            <TooltipContent role="tooltip" class="exam-mode-tooltip" side="top" :side-offset="8" :collision-padding="16">{{ option.description }}</TooltipContent>
          </TooltipRoot>
        </TooltipProvider>
      </div>
      <p>{{ modes.find(option => option.value === mode)?.description }}</p>
      <p>영역별 남은 시간은 다음 영역으로 이월되지 않으며, 답안은 자동 저장됩니다.</p>
      <div class="actions"><Button variant="outline" :disabled="!!busy" @click="dialog?.close()">돌아가기</Button><Button :disabled="!!busy" :aria-busy="!!busy" @click="start">{{ busy ? '시작 중…' : '응시 시작' }}</Button></div></template>
  </dialog>
</template>
