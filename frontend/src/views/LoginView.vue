<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowRight } from '@lucide/vue'
import { api, errorMessage } from '@/api'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader } from '@/components/ui/card'

const route = useRoute()
const formError = ref('')
const loading = ref(true)
const googleEnabled = ref(false)

function continueWithGoogle() {
  if (!googleEnabled.value) return
  window.location.assign('/oauth2/authorization/google')
}

onMounted(async () => {
  if (route.query.error === 'google') formError.value = 'Google 로그인에 실패했습니다.'
  try {
    const configuration = await api<{ googleEnabled: boolean }>('/auth/configuration')
    googleEnabled.value = configuration.googleEnabled
  } catch (error) {
    formError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <section class="login-page" aria-labelledby="login-heading">
    <Card class="login-card">
      <CardHeader class="login-card-header">
        <div class="login-brand" aria-label="Nacho">
          <span class="login-brand-mark" aria-hidden="true">N</span>
          <span>Nacho</span>
        </div>
        <div class="login-form-heading">
          <h1 id="login-heading">로그인</h1>
        </div>
      </CardHeader>

      <CardContent class="login-card-content">
        <div class="login-form">
          <p v-if="formError" class="login-form-error" role="alert">{{ formError }}</p>
          <p v-else-if="!loading && !googleEnabled" id="google-login-unavailable" class="login-form-error" role="status">
            Google 로그인 설정이 필요합니다.
          </p>
          <Button
            class="login-submit"
            variant="outline"
            size="lg"
            type="button"
            :disabled="loading || !googleEnabled"
            :aria-describedby="!loading && !googleEnabled ? 'google-login-unavailable' : undefined"
            @click="continueWithGoogle"
          >
            <span class="google-login-label"><span class="google-mark" aria-hidden="true">G</span>Google로 계속하기</span>
            <ArrowRight aria-hidden="true" />
          </Button>
        </div>
      </CardContent>
    </Card>
  </section>
</template>
