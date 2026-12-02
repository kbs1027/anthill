import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// 개발 서버: REST와 WebSocket을 edge-gateway(:8080)로 넘긴다. 브라우저 입장에서는 같은 출처다.
// 개발 서버(5173)에서는 nginx가 하는 단계(A-03, A-05, A-09 등)를 이 프록시가 한다. 실시간 흐름 지도: docs/architecture/realtime-flow.md
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api': 'http://localhost:8080',
      '/ws': { target: 'ws://localhost:8080', ws: true },
    },
  },
})
