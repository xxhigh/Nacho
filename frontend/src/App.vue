<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch, watchEffect } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { BookOpen, Calculator, ChartColumn, ChevronsUpDown, GitBranch, ListOrdered, LogOut, Menu, Settings, X } from '@lucide/vue'
import {
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuPortal,
  DropdownMenuRoot,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from 'reka-ui'
import { Button } from '@/components/ui/button'
import { api, clearCsrfToken } from '@/api'
import { clearAuthenticationCache, currentUser, isAdministrator, type AuthUser } from '@/auth'
import { isMobileAllowedPath, MOBILE_ACCESS_QUERY } from '@/mobile-access'
import { TIP_SUBJECTS, tipPath, tipSubject } from '@/tip-subjects'
const route = useRoute()
const router = useRouter()
const examMode = computed(() => route.path.startsWith('/attempts/'))
const loginMode = computed(() => route.path === '/login')
const sidebarCollapsed = ref(window.localStorage.getItem('skct.sidebar.collapsed') === 'true')
const user = ref<AuthUser>()
const avatarFailed = ref(false)
const signingOut = ref(false)
const mobileHistoryOnly = ref(window.matchMedia(MOBILE_ACCESS_QUERY).matches)
// 사이드바가 없는 좁은 화면(1024px 미만)에서 햄버거 버튼으로 여닫는 메뉴 상태입니다.
const menuOpen = ref(false)
const mobileAccessMedia = window.matchMedia(MOBILE_ACCESS_QUERY)
const currentPage = computed(() => {
  if (route.path === '/admin') return '문항 관리'
  if (route.path === '/history') return '응시기록'
  if (route.path === '/practice') return '과목·유형별 연습'
  if (route.path.startsWith('/tips/')) return `풀이 Tip · ${tipSubject(route.params.subject)?.name ?? ''}`
  if (route.path.startsWith('/results/')) return '응시 결과'
  return '시험 연습'
})
const tipIcons: Record<string, unknown> = {
  'verbal-comprehension': BookOpen,
  'data-interpretation': ChartColumn,
  'creative-math': Calculator,
  'verbal-reasoning': GitBranch,
  'sequence-reasoning': ListOrdered,
}
const userName = computed(() => user.value?.displayName?.trim() || 'Google 사용자')
const userInitial = computed(() => userName.value.slice(0, 1).toUpperCase())
const showAvatar = computed(() => Boolean(user.value?.avatarUrl) && !avatarFailed.value)
const showAdminNavigation = computed(() => isAdministrator(user.value))

function closeMenu() {
  menuOpen.value = false
}

function toggleSidebar() {
  sidebarCollapsed.value = !sidebarCollapsed.value
  window.localStorage.setItem('skct.sidebar.collapsed', String(sidebarCollapsed.value))
}

async function signOut() {
  if (signingOut.value) return
  signingOut.value = true
  try { await api<void>('/auth/logout', { method: 'POST' }) } catch { /* 세션 만료 상태도 로그아웃으로 처리합니다. */ }
  clearCsrfToken()
  clearAuthenticationCache()
  await router.replace('/login')
}

async function applyMobileAccess(event?: MediaQueryListEvent) {
  mobileHistoryOnly.value = event?.matches ?? mobileAccessMedia.matches
  // 첫 진입 시 라우터의 초기 이동이 끝나기 전에는 route.path가 '/'라서 허용 경로도 응시기록으로 튕깁니다.
  await router.isReady()
  if (mobileHistoryOnly.value && !isMobileAllowedPath(route.path)) void router.replace('/history')
}

function blockTabKey(event: KeyboardEvent) {
  if (event.key === 'Escape' && menuOpen.value) {
    closeMenu()
    return
  }
  if (event.key !== 'Tab') return
  event.preventDefault()
  event.stopImmediatePropagation()
}

// 메뉴에서 고른 링크로 이동하면 메뉴를 닫습니다.
watch(() => route.fullPath, closeMenu)

onMounted(async () => {
  window.addEventListener('keydown', blockTabKey, true)
  mobileAccessMedia.addEventListener('change', applyMobileAccess)
  void applyMobileAccess()
  if (loginMode.value) return
  user.value = await currentUser()
})

watchEffect(() => {
  document.documentElement.classList.toggle('exam-route', examMode.value)
  document.body.classList.toggle('exam-route', examMode.value)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', blockTabKey, true)
  mobileAccessMedia.removeEventListener('change', applyMobileAccess)
  document.documentElement.classList.remove('exam-route')
  document.body.classList.remove('exam-route')
})
</script>

<template>
  <a class="skip-link" href="#main">본문으로 이동</a>
  <div v-if="loginMode" class="login-app-shell">
    <main id="main" tabindex="-1"><RouterView :key="route.path" /></main>
  </div>
  <div v-else-if="examMode" class="exam-app-shell">
    <main id="main" tabindex="-1"><RouterView :key="route.path" /></main>
  </div>
  <div v-else class="app-shell" :class="{ 'sidebar-collapsed': sidebarCollapsed }">
    <aside class="rail">
      <div class="rail-head">
        <RouterLink :to="mobileHistoryOnly ? '/history' : '/'" class="brand" :aria-label="mobileHistoryOnly ? 'Nacho, 응시기록' : 'Nacho, 시험 목록'">
          <span class="brand-mark">N</span>
          <span class="brand-copy">Nacho<small>인적성 연습실</small></span>
        </RouterLink>
        <Button class="sidebar-toggle" variant="ghost" size="icon" type="button" :aria-label="sidebarCollapsed ? '사이드바 펼치기' : '사이드바 접기'" :aria-expanded="!sidebarCollapsed" @click="toggleSidebar">
          <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="4" width="18" height="16" rx="2" /><path d="M9 4v16M14 9l-3 3 3 3" /></svg>
        </Button>
        <Button class="menu-toggle" variant="ghost" size="icon" type="button" :aria-label="menuOpen ? '메뉴 닫기' : '메뉴 열기'" :aria-expanded="menuOpen" aria-controls="primary-navigation" @click="menuOpen = !menuOpen">
          <X v-if="menuOpen" :size="20" aria-hidden="true" />
          <Menu v-else :size="20" aria-hidden="true" />
        </Button>
      </div>
      <div v-if="menuOpen" class="menu-backdrop" aria-hidden="true" @click="closeMenu"></div>
      <nav id="primary-navigation" aria-label="주 메뉴" :class="{ open: menuOpen }">
        <div class="nav-group">
          <p class="nav-label">학습</p>
          <RouterLink v-if="!mobileHistoryOnly" to="/" :class="{ active: route.path === '/' }" aria-label="시험 연습">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 6.5A2.5 2.5 0 0 1 6.5 4H20v15H6.5A2.5 2.5 0 0 1 4 16.5v-10Z" /><path d="M4 16.5A2.5 2.5 0 0 1 6.5 14H20M8 8h8" /></svg>
            <span class="nav-text">시험 연습</span>
          </RouterLink>
          <RouterLink v-if="!mobileHistoryOnly" to="/practice" :class="{ active: route.path === '/practice' }" aria-label="과목·유형별 연습">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 4h14v16H5zM9 8h6M9 12h6M9 16h3" /></svg>
            <span class="nav-text">과목·유형별 연습</span>
          </RouterLink>
          <RouterLink to="/history" :class="{ active: route.path === '/history' || route.path.startsWith('/results/') }" aria-label="응시기록">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M3 12a9 9 0 1 0 3-6.7L3 8" /><path d="M3 3v5h5M12 7v5l3 2" /></svg>
            <span class="nav-text">응시기록</span>
          </RouterLink>
        </div>
        <div class="nav-group">
          <p class="nav-label">풀이 Tip</p>
          <RouterLink v-for="subject in TIP_SUBJECTS" :key="subject.key" :to="tipPath(subject.key)" :class="{ active: route.path === tipPath(subject.key) }" :aria-label="`${subject.name} 풀이 Tip`">
            <component :is="tipIcons[subject.key]" :size="16" aria-hidden="true" />
            <span class="nav-text">{{ subject.name }}</span>
          </RouterLink>
        </div>
        <div v-if="showAdminNavigation && !mobileHistoryOnly" class="nav-group">
          <p class="nav-label">관리</p>
          <RouterLink to="/admin" :class="{ active: route.path === '/admin' }" aria-label="문항 관리">
            <svg viewBox="0 0 24 24" aria-hidden="true"><ellipse cx="12" cy="6" rx="7" ry="3" /><path d="M5 6v6c0 1.7 3.1 3 7 3s7-1.3 7-3V6M5 12v6c0 1.7 3.1 3 7 3s7-1.3 7-3v-6" /></svg>
            <span class="nav-text">문항 관리</span>
          </RouterLink>
        </div>
      </nav>
      <DropdownMenuRoot>
        <DropdownMenuTrigger as-child>
          <button type="button" class="rail-account" :aria-label="`${userName} 계정 메뉴`">
            <span class="account-avatar">
              <img v-if="showAvatar" :src="user?.avatarUrl" :alt="`${userName} 프로필 이미지`" referrerpolicy="no-referrer" @error="avatarFailed = true" />
              <span v-else aria-hidden="true">{{ userInitial }}</span>
            </span>
            <span class="account-copy">
              <strong>{{ userName }}</strong>
              <small>{{ user?.email || 'Google 계정' }}</small>
            </span>
            <ChevronsUpDown class="account-menu-icon" :size="14" aria-hidden="true" />
          </button>
        </DropdownMenuTrigger>
        <DropdownMenuPortal>
          <DropdownMenuContent class="account-menu" side="top" align="start" :side-offset="8" :collision-padding="8">
            <DropdownMenuLabel class="account-menu-label">
              <strong>{{ userName }}</strong>
              <span>{{ user?.email || 'Google 계정' }}</span>
            </DropdownMenuLabel>
            <DropdownMenuSeparator class="account-menu-separator" />
            <DropdownMenuItem class="account-menu-item" disabled>
              <Settings :size="15" aria-hidden="true" />
              <span>설정</span>
              <small>준비 중</small>
            </DropdownMenuItem>
            <DropdownMenuItem class="account-menu-item account-menu-logout" :disabled="signingOut" @select="signOut">
              <LogOut :size="15" aria-hidden="true" />
              <span>{{ signingOut ? '로그아웃 중…' : '로그아웃' }}</span>
            </DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenuPortal>
      </DropdownMenuRoot>
    </aside>
    <div class="app-stage">
      <header class="workspace-bar" aria-label="현재 위치">
        <span>Nacho</span><span aria-hidden="true">/</span><strong>{{ currentPage }}</strong>
      </header>
      <div class="workspace">
        <main id="main" tabindex="-1"><RouterView :key="route.path" /></main>
        <footer class="footer"><span>Nacho · 인적성 연습실</span><span>선택한 답안은 서버에 저장됩니다.</span></footer>
      </div>
    </div>
  </div>
</template>
