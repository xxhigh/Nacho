import { createApp } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import '@fontsource-variable/inter'
import '@fontsource/ibm-plex-sans-kr/400.css'
import '@fontsource/ibm-plex-sans-kr/700.css'
import 'katex/dist/katex.min.css'
import './style.css'
import App from './App.vue'
import { currentUser } from './auth'
import { isMobileAllowedPath, isMobileViewport } from './mobile-access'
import { tipPath, tipSubject } from './tip-subjects'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', component: () => import('./views/LoginView.vue') },
    { path: '/', component: () => import('./views/ExamsView.vue') },
    { path: '/practice', component: () => import('./views/PracticeView.vue') },
    { path: '/tips', redirect: () => ({ path: tipPath() }) },
    {
      path: '/tips/:subject',
      component: () => import('./views/TipsView.vue'),
      beforeEnter: to => (tipSubject(to.params.subject) ? true : { path: tipPath(), replace: true }),
    },
    { path: '/history', component: () => import('./views/HistoryView.vue') },
    { path: '/attempts/:id', component: () => import('./views/AttemptView.vue') },
    { path: '/results/:id', component: () => import('./views/ResultView.vue') },
    { path: '/admin', component: () => import('./views/AdminView.vue') },
    { path: '/:pathMatch(.*)*', component: () => import('./views/NotFoundView.vue') },
  ],
  scrollBehavior: () => ({ top: 0 }),
})

router.beforeEach(async (to) => {
  if (to.path === '/login') return true
  try {
    if (await currentUser()) {
      if (isMobileViewport() && !isMobileAllowedPath(to.path)) return { path: '/history', replace: true }
      return true
    }
  } catch {
    // 연결 오류도 인증되지 않은 상태로 처리하고 로그인 화면에서 다시 시도합니다.
  }
  return { path: '/login', query: { redirect: to.fullPath } }
})

createApp(App).use(router).mount('#app')
