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

watch(theme, (value, previous) => {
  document.documentElement.dataset.theme = value
  if (previous) save('theme', value)
}, { immediate: true })
</script>

<template>
  <header class="topbar">
    <div class="wrap bar">
      <div class="brand"><img src="/mark.svg" alt="" width="32" height="32">ExamTracker</div>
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
