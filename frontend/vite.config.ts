import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// In development the dashboard runs on :5173 and proxies API calls to the Spring Boot app,
// so the browser only ever talks to one origin (no CORS, same as production behind Nginx).
export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    proxy: {
      '/api': { target: process.env.VITE_API_TARGET ?? 'http://localhost:8081', changeOrigin: false },
    },
  },
})
