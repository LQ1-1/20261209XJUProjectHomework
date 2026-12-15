import { readFileSync } from 'node:fs'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const { EXAMTRACKER_TLS_CERT: cert, EXAMTRACKER_TLS_KEY: key } = process.env
const target = process.env.EXAMTRACKER_API_ORIGIN || 'http://127.0.0.1:8080'
if (!!cert !== !!key) throw new Error('Set both EXAMTRACKER_TLS_CERT and EXAMTRACKER_TLS_KEY')

export default defineConfig({
  plugins: [vue()],
  server: {
    https: cert && key ? { cert: readFileSync(cert), key: readFileSync(key) } : undefined,
    proxy: {
      '/api/v1/public/': target,
      '/api/v1/auth/': target,
      '/api/v1/admin/': target,
    },
  },
})
