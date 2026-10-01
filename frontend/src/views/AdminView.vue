<script setup lang="ts">
import { reactive, ref } from 'vue'
import { api, errorMessage } from '../api'
import type { ImportReport, Issue, UnclassifiedPage, UnclassifiedQuestion } from '../types'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import ContentBlock from '@/components/ContentBlock.vue'

const key = ref('')
const busy = ref(false)
const error = ref('')
const report = ref<ImportReport>()
const issues = ref<Issue[]>()
const uploaded = ref<{ url: string; byteSize: number }>()
const file = ref<File>()
const classifications = ref<UnclassifiedPage>()
const selections = reactive<Record<string, string>>({})
const saving = ref('')
function chooseFile(event: Event) { file.value = (event.target as HTMLInputElement).files?.[0]; uploaded.value = undefined }
async function run(action: 'import' | 'issues' | 'upload' | 'classifications') {
  if (busy.value) return
  if (!key.value.trim()) { error.value = '관리자 키를 입력해주세요.'; return }
  busy.value = true; error.value = ''
  const headers = { 'X-Admin-Token': key.value }
  try {
    if (action === 'import') {
      report.value = await api<ImportReport>('/admin/imports', { method: 'POST', headers })
      issues.value = await api<Issue[]>('/admin/issues', { headers })
      classifications.value = await api<UnclassifiedPage>('/admin/classifications/unclassified?limit=20', { headers })
    } else if (action === 'issues') issues.value = await api<Issue[]>('/admin/issues', { headers })
    else if (action === 'classifications') classifications.value = await api<UnclassifiedPage>('/admin/classifications/unclassified?limit=20', { headers })
    else {
      if (!file.value) throw new Error('업로드할 이미지를 선택해주세요.')
      if (file.value.size > 10 * 1024 * 1024) throw new Error('이미지는 10MB 이하로 업로드해주세요.')
      const body = new FormData(); body.append('file', file.value)
      uploaded.value = await api('/admin/media', { method: 'POST', headers, body })
    }
  } catch (e) { error.value = errorMessage(e) }
  finally { busy.value = false }
}

async function classify(item: UnclassifiedQuestion) {
  const typeKey = selections[item.id]
  if (!typeKey) { error.value = '지정할 유형을 선택해주세요.'; return }
  if (!key.value.trim()) { error.value = '관리자 키를 입력해주세요.'; return }
  saving.value = item.id
  error.value = ''
  try {
    await api(`/admin/questions/${item.id}/classification`, {
      method: 'PUT', headers: { 'X-Admin-Token': key.value }, body: JSON.stringify({ typeKey }),
    })
    if (classifications.value) {
      classifications.value.questions = classifications.value.questions.filter(question => question.id !== item.id)
      classifications.value.total = Math.max(0, classifications.value.total - 1)
    }
    delete selections[item.id]
  } catch (e) { error.value = errorMessage(e) }
  finally { saving.value = '' }
}
</script>

<template>
  <div class="page-top"><span>콘텐츠 작업 공간</span><span>관리자</span></div>
  <header class="page-heading"><h1>문항을 준비하는 곳.</h1><p>문항을 가져오고, 검수가 필요한 내용을 확인하세요.</p></header>
  <div v-if="error" class="error" role="alert">{{ error }}</div>
  <label class="admin-key">관리자 키<Input v-model="key" type="password" autocomplete="off" :aria-invalid="!!error" /><span class="helper">관리자 키는 이 화면을 떠나면 지워집니다.</span></label>
  <p v-if="busy" role="status">처리 중입니다. 문항 가져오기는 잠시 걸릴 수 있습니다…</p>
  <Card as="section" class="admin-section gap-0 shadow-none"><h2>시험 문항 가져오기</h2><p>준비된 문항 폴더에서 시험을 등록합니다. 기존 문항은 갱신되며, 진행 중인 응시 기록은 유지됩니다.</p><div class="actions start"><Button :disabled="busy" @click="run('import')">문항 가져오기</Button><Button variant="outline" :disabled="busy" @click="run('issues')">검수 목록 확인</Button></div>
    <div v-if="report" class="success" role="status">{{ report.exams }}회차 · {{ report.imported }}문항 처리 · 검수 필요 {{ report.needsReview }}문항<template v-if="report.errors.length"><p v-for="message in report.errors" :key="message">{{ message }}</p></template></div>
  </Card>
  <Card as="section" class="admin-section gap-0 shadow-none"><h2>미분류 문항 분류</h2><p>자동 분류되지 않은 문항의 문제와 보기를 확인하고 알맞은 유형을 지정합니다. 한 번에 최대 20문항을 불러옵니다.</p><Button variant="outline" :disabled="busy || !!saving" @click="run('classifications')">미분류 문항 불러오기</Button>
    <div v-if="classifications" class="classification-workspace">
      <p class="classification-summary" role="status">분류 대기 {{ classifications.total }}문항</p>
      <p v-if="!classifications.questions.length" class="empty">분류할 문항이 없습니다.</p>
      <article v-for="item in classifications.questions" :key="item.id" class="classification-item">
        <header><div><span>{{ item.subjectName }}</span><h3>{{ item.title }} · {{ item.number }}번</h3></div><span class="quiet">원문 {{ item.number }}번</span></header>
        <div class="classification-question"><ContentBlock :block="item.content.question" /><ContentBlock :block="item.content.passage" />
          <ol><li v-for="choice in item.content.choices" :key="choice.number"><strong>{{ choice.number }}</strong><ContentBlock :block="choice.content" /></li></ol>
        </div>
        <div class="classification-controls"><label :for="`classification-${item.id}`">문제 유형</label><select :id="`classification-${item.id}`" v-model="selections[item.id]" :disabled="!!saving"><option value="" disabled>유형을 선택하세요</option><option v-for="type in item.types" :key="type.key" :value="type.key">{{ type.name }}</option></select><Button :disabled="!!saving || !selections[item.id]" @click="classify(item)">{{ saving === item.id ? '저장 중…' : '유형 저장' }}</Button></div>
      </article>
    </div>
  </Card>
  <Card as="section" class="admin-section gap-0 shadow-none"><h2>이미지 업로드</h2><p>JPEG, PNG, GIF, WebP · 최대 10MB</p><label class="file-input">이미지 파일<Input type="file" accept="image/jpeg,image/png,image/gif,image/webp" :disabled="busy" @change="chooseFile" /></label><Button variant="outline" :disabled="busy || !file" @click="run('upload')">이미지 업로드</Button>
    <div v-if="uploaded" class="upload-result"><p role="status">이미지가 업로드되었습니다.</p><a :href="uploaded.url" target="_blank" rel="noopener">업로드 이미지 열기 ↗</a><code>{{ uploaded.url }}</code><p class="helper">현재는 이미지 보관까지 지원합니다. 문항 연결은 별도 편집 기능이 필요합니다.</p><img :src="uploaded.url" alt="업로드한 이미지 미리보기" /></div>
  </Card>
  <Card v-if="issues" as="section" class="admin-section gap-0 shadow-none"><h2>검수가 필요한 문항 <span class="quiet">{{ issues.length }}</span></h2><p v-if="!issues.length">검수가 필요한 문항이 없습니다.</p><article v-for="item in issues" :key="`${item.sourceKey}-${item.number}`" class="issue-row"><h3>{{ item.title }} · {{ item.number }}번</h3><ul><li v-for="reason in item.issues" :key="reason">{{ reason }}</li></ul></article></Card>
</template>
