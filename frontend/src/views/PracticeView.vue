<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { BookOpenCheck, ChevronRight } from '@lucide/vue'
import { api, errorMessage } from '@/api'
import { currentUser } from '@/auth'
import { remember } from '@/sessions'
import type { PracticeSubject, PracticeType } from '@/types'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'

const router = useRouter()
const subjects = ref<PracticeSubject[]>([])
const loading = ref(true)
const error = ref('')
const busy = ref('')
const total = computed(() => subjects.value.reduce((sum, subject) => sum + subject.count, 0))

async function load() {
  loading.value = true
  error.value = ''
  try { subjects.value = await api<PracticeSubject[]>('/practice/catalog') }
  catch (e) { error.value = errorMessage(e) }
  finally { loading.value = false }
}

async function start(subject: PracticeSubject, type?: PracticeType) {
  const key = `${subject.key}:${type?.key ?? 'all'}`
  if (busy.value || (type ? type.count : subject.count) === 0) return
  busy.value = key
  error.value = ''
  try {
    const user = await currentUser()
    if (!user) throw new Error('로그인이 필요합니다.')
    const available = type?.count ?? subject.count
    const title = `${subject.name}${type ? ` · ${type.name}` : ' 과목 연습'}`
    const started = await api<{ id: string; token: string }>('/practice/attempts', {
      method: 'POST',
      body: JSON.stringify({ subjectKey: subject.key, typeKey: type?.key ?? null, count: Math.min(20, available) }),
    })
    remember({ ...started, title, createdAt: new Date().toISOString(), submitted: false, ownerId: user.id })
    await router.push(`/attempts/${started.id}`)
  } catch (e) { error.value = errorMessage(e) }
  finally { busy.value = '' }
}

onMounted(load)
</script>

<template>
  <section class="practice-library" aria-labelledby="practice-heading">
    <header class="practice-library-head">
      <div><h1 id="practice-heading">과목·유형별 연습</h1><p>전체 회차의 {{ total.toLocaleString('ko-KR') }}문항에서 원하는 묶음을 골라 20문항씩 연습합니다.</p></div>
      <Badge variant="outline">시간 제한 없음</Badge>
    </header>
    <div v-if="error" class="error" role="alert">{{ error }} <Button variant="link" @click="load">다시 불러오기</Button></div>
    <p v-if="loading" class="empty" role="status">문항 분류를 불러오고 있습니다…</p>
    <div v-else class="practice-subjects">
      <article v-for="subject in subjects" :key="subject.key" class="practice-subject-card">
        <header>
          <span class="practice-subject-icon" aria-hidden="true"><BookOpenCheck :size="20" /></span>
          <div><h2>{{ subject.name }}</h2><p>{{ subject.count.toLocaleString('ko-KR') }}문항</p></div>
          <Button size="sm" :disabled="!subject.count || !!busy" @click="start(subject)">과목 연습 <ChevronRight :size="14" /></Button>
        </header>
        <div v-if="subject.key !== 'sequence-reasoning'" class="practice-types" :aria-label="`${subject.name} 문제 유형`">
          <button v-for="type in subject.types" :key="type.key" type="button" :disabled="!type.count || !!busy" @click="start(subject, type)">
            <span>{{ type.name }}</span><strong>{{ type.count }}</strong>
          </button>
        </div>
        <p v-else class="classification-note">수열추리는 따로 유형별 연습을 제공하지 않습니다.</p>
        <p v-if="subject.key !== 'sequence-reasoning' && subject.unclassifiedCount" class="classification-note">자동 분류되지 않은 {{ subject.unclassifiedCount }}문항은 ‘미분류’ 연습에 포함됩니다.</p>
      </article>
    </div>
  </section>
</template>
