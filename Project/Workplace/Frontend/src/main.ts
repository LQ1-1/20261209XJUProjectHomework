import { createApp, watch } from 'vue'
import { createI18n } from 'vue-i18n'
import '@fontsource-variable/space-grotesk'
import './shared/theme.css'
import { load, resolveLocale, save } from './shared/preferences'
import en from './locales/en'
import zh from './locales/zh-CN'

const path = location.pathname
const admin = /^\/admin\/?$/.test(path)
const rezeption = /^\/ai-rezeption\/?$/.test(path)
const { default: App } = await (admin ? import('./admin/Admin.vue')
  : rezeption ? import('./public/rezeption/AiRezeption.vue')
  : import('./App.vue'))

const i18n = createI18n({
  legacy: false,
  locale: resolveLocale(load('locale'), navigator.language),
  fallbackLocale: 'en',
  messages: { en, 'zh-CN': zh },
})
watch(i18n.global.locale, (value, previous) => {
  document.documentElement.lang = value
  document.title = i18n.global.t(admin ? 'admin.title' : rezeption ? 'rezeption.title' : 'title') + ' · ExamTracker'
  if (previous) save('locale', value)
}, { immediate: true })

createApp(App).use(i18n).mount('#app')
