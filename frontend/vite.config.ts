import path from 'node:path'
import tailwindcss from '@tailwindcss/vite'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue(), tailwindcss()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
  },
  server: {
    port: 5173,
    proxy: {
      '/api': { target: process.env.API_PROXY_TARGET ?? 'http://localhost:8081', changeOrigin: true },
      '/oauth2': { target: process.env.API_PROXY_TARGET ?? 'http://localhost:8081', changeOrigin: true },
      '/login/oauth2': { target: process.env.API_PROXY_TARGET ?? 'http://localhost:8081', changeOrigin: true },
    },
  },
})
