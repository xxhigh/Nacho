<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
const route = useRoute()
const examMode = computed(() => route.path.startsWith('/attempts/'))
</script>

<template>
  <a class="skip-link" href="#main">본문으로 이동</a>
  <div v-if="examMode" class="exam-app-shell">
    <main id="main" tabindex="-1"><RouterView :key="route.path" /></main>
  </div>
  <div v-else class="app-shell">
    <header class="rail">
      <RouterLink to="/" class="brand" aria-label="차근, 시험 목록"><span class="brand-mark">c.</span><span>차근<small>인적성 연습실</small></span></RouterLink>
      <nav aria-label="주 메뉴">
        <RouterLink to="/" :class="{ active: route.path !== '/admin' }">시험 연습 <span aria-hidden="true">↗</span></RouterLink>
        <RouterLink to="/admin" :class="{ active: route.path === '/admin' }">문항 관리 <span aria-hidden="true">↗</span></RouterLink>
      </nav>
      <p class="rail-note">한 문제씩,<br />차근차근.</p>
    </header>
    <div class="workspace">
      <main id="main" tabindex="-1"><RouterView :key="route.path" /></main>
      <footer class="footer"><span>차근 · 인적성 연습실</span><span>선택한 답안은 서버에 저장됩니다.</span></footer>
    </div>
  </div>
</template>
