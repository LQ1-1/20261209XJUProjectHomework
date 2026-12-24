<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ChevronDown, CircleHelp, Globe, Monitor, Moon, Sun, X } from '@lucide/vue'
import { load, resolveTheme, save, themes } from './preferences'

defineProps<{ admin?: boolean }>()
const { locale, t } = useI18n()
const theme = ref(resolveTheme(load('theme')))
const icons = { system: Monitor, light: Sun, dark: Moon }
const guide = ref<HTMLDialogElement>()
const path = typeof location === 'undefined' ? '/' : location.pathname
const onRezeption = /^\/ai-rezeption\/?$/.test(path)

watch(theme, (value, previous) => {
  document.documentElement.dataset.theme = value
  if (previous) save('theme', value)
}, { immediate: true })
</script>

<template>
  <header class="topbar">
    <div class="wrap bar">
      <a class="brand" href="/" :aria-label="t('title')"><img src="/mark.svg" alt="" width="32" height="32">ExamTracker</a>
      <nav v-if="!admin" class="main-nav" :aria-label="t('nav.label')">
        <a href="/" :aria-current="onRezeption ? undefined : 'page'">{{ t('nav.examSearch') }}</a>
        <a href="/ai-rezeption" :aria-current="onRezeption ? 'page' : undefined">{{ t('nav.aiRezeption') }}</a>
      </nav>
      <div class="tools">
        <label class="picker">
          <Globe :size="18" />
          <span>{{ locale === 'en' ? 'English' : '简体中文' }}</span>
          <ChevronDown :size="15" />
          <select v-model="locale" :aria-label="t('language')">
            <option lang="zh-CN" value="zh-CN">简体中文</option>
            <option lang="en" value="en">English</option>
          </select>
        </label>
        <label class="picker">
          <component :is="icons[theme]" :size="19" />
          <span>{{ t(theme) }}</span>
          <ChevronDown :size="15" />
          <select v-model="theme" :aria-label="t('theme')">
            <option v-for="mode in themes" :key="mode" :value="mode">{{ t(mode) }}</option>
          </select>
        </label>
        <slot v-if="admin" />
        <button v-else class="help" :aria-label="t('help')" :title="t('help')" @click="guide?.showModal()">
          <CircleHelp :size="21" />
        </button>
      </div>
    </div>
  </header>
  <dialog v-if="!admin" ref="guide" aria-labelledby="guide-title" class="guide">
    <div class="row">
      <h2 id="guide-title">{{ t('help') }}</h2>
      <button :aria-label="t('close')" @click="guide?.close()"><X /></button>
    </div>
    <p v-for="index in [0,1,2]" :key="index">{{ t('guidance.' + index) }}</p>
  </dialog>
</template>

<style scoped>
.brand { text-decoration: none; color: var(--ink); }
.main-nav { display: flex; align-items: center; gap: 22px; margin-right: auto; margin-left: 30px; font-size: 15px; font-weight: 500; }
.main-nav a { display: inline-flex; align-items: center; min-height: 40px; color: var(--muted); text-decoration: none; border-bottom: 2px solid transparent; }
.main-nav a:hover { color: var(--ink); }
.main-nav a[aria-current=page] { color: var(--ink); border-bottom-color: var(--red); }
@media (max-width: 740px) {
  .main-nav { margin-left: 8px; margin-right: 0; gap: 12px; font-size: 13px; order: 3; width: 100%; border-top: 1px solid var(--line); justify-content: flex-start; }
  .bar { height: auto; min-height: 64px; padding: 8px 0; flex-wrap: wrap; }
}
</style>
