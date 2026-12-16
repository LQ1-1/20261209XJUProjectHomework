import { readFileSync } from 'node:fs'
import { defineConfig, type ProxyOptions } from 'vite'
import vue from '@vitejs/plugin-vue'

const { EXAMTRACKER_TLS_CERT: cert, EXAMTRACKER_TLS_KEY: key } = process.env
const target = process.env.EXAMTRACKER_API_ORIGIN || 'http://127.0.0.1:8080'
if (!!cert !== !!key) throw new Error('Set both EXAMTRACKER_TLS_CERT and EXAMTRACKER_TLS_KEY')

const loopbackHost = /^(?:localhost|127\.0\.0\.1|\[::1\])(?::\d+)?$/i
const loopbackAddresses = new Set(['127.0.0.1', '::1', '::ffff:127.0.0.1'])
const authProxy: ProxyOptions = {
  target,
  configure(proxy) {
    proxy.on('proxyRes', (response, request) => {
      const cookies = response.headers['set-cookie']
      if (!cookies || !loopbackHost.test(request.headers.host ?? '')
        || !loopbackAddresses.has(request.socket.remoteAddress ?? '')) return

      // Let the browser send its session cookie through the local HTTP dev proxy.
      response.headers['set-cookie'] = cookies.map(cookie =>
        cookie.startsWith('JSESSIONID=') ? cookie.replace(/;\s*Secure(?=\s*(?:;|$))/i, '') : cookie,
      )
    })
  },
}

export default defineConfig(({ isPreview }) => ({
  plugins: [vue()],
  server: {
    https: cert && key ? { cert: readFileSync(cert), key: readFileSync(key) } : undefined,
    proxy: {
      '/api/v1/public/': target,
      '/api/v1/auth/': !isPreview && !cert && loopbackHost.test(new URL(target).hostname)
        ? authProxy : target,
      '/api/v1/admin/': target,
    },
  },
}))
