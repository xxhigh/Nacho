<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ArrowUpRight, FileClock } from '@lucide/vue'
import { api } from '../api'
import { markSubmitted, sessions, tokenHeader } from '../sessions'
import { currentUser } from '@/auth'

const history = ref<ReturnType<typeof sessions>>([])
const loading = ref(true)
const dateTime = new Intl.DateTimeFormat('ko-KR', {
  year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
})

function formattedDate(value: string) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '시작 시간 미상' : dateTime.format(date)
}

async function synchronize() {
  const user = await currentUser()
  const saved = user ? sessions(user.id) : []
  await Promise.all(saved.filter(item => !item.submitted).map(async item => {
    try {
      const status = await api<{ submittedAt: string | null }>(`/attempts/${item.id}/status`, {
        headers: tokenHeader(item.id),
      })
      if (status.submittedAt) markSubmitted(item.id)
    } catch {
      // 네트워크 오류가 기존 응시기록을 지우거나 제출 상태를 추측하게 하지 않습니다.
    }
  }))
  history.value = user ? sessions(user.id) : []
  loading.value = false
}

onMounted(synchronize)
</script>

<template>
  <section class="history-library" aria-labelledby="history-heading">
    <header class="history-library-head">
      <div>
        <h1 id="history-heading">응시기록</h1>
        <p>이 브라우저에서 시작한 시험 {{ history.length }}건</p>
      </div>
    </header>

    <p v-if="loading" class="history-empty" role="status">응시 상태를 확인하고 있습니다…</p>
    <div v-else-if="history.length" class="history-records">
      <article
        v-for="item in history"
        :key="item.id"
        class="history-row"
        :class="{ 'is-submitted': item.submitted }"
      >
        <span class="history-row-icon" aria-hidden="true"><FileClock :size="17" :stroke-width="1.7" /></span>
        <span class="history-info">
          <strong>{{ item.title }}</strong>
          <span>{{ item.submitted ? '제출 완료' : '미제출' }}</span>
        </span>
        <time :datetime="item.createdAt">{{ formattedDate(item.createdAt) }}</time>
        <RouterLink v-if="item.submitted" :to="`/results/${item.id}`" class="history-action">결과 보기 <ArrowUpRight :size="14" aria-hidden="true" /></RouterLink>
        <span v-else class="history-action history-action-unavailable">결과 없음</span>
      </article>
    </div>

    <div v-else class="history-empty">
      <h2>아직 응시기록이 없습니다.</h2>
      <p>모의고사를 시작하면 진행 상태와 제출 결과가 여기에 표시됩니다.</p>
      <RouterLink to="/" class="button primary">시험 목록으로</RouterLink>
    </div>
  </section>
</template>
