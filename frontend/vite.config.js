import { fileURLToPath, URL } from 'node:url'

import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import vueDevTools from 'vite-plugin-vue-devtools'
import { keyboardZoomDiagnosticsPlugin } from './vite-plugins/keyboardZoomDiagnostics.js'
import { thirdPartyLicensesPlugin } from './vite-plugins/thirdPartyLicenses.js'

// Keeps the browser's Host header: the backend accepts API writes only from its own origin
// (SecurityHeadersAndOriginFilter), and the string shorthand would rewrite Host to :8080 while
// Origin stays :5173, so every POST/PUT/DELETE in `npm run dev` answered 403.
const API_PROXY = { target: 'http://localhost:8080', changeOrigin: false }

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    vue(),
    vueDevTools(),
    keyboardZoomDiagnosticsPlugin(),
    // third-party-licenses.json for Einstellungen → Hilfe (#18)
    thirdPartyLicensesPlugin(fileURLToPath(new URL('.', import.meta.url))),
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    },
  },
  server: {
    proxy: { '/api': API_PROXY }
  },
  preview: {
    proxy: { '/api': API_PROXY }
  }
})
