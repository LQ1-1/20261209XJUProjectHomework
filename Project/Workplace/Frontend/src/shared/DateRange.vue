<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { CalendarDays } from '@lucide/vue'
import { displayDate } from './dates'
import type { Locale } from './preferences'

const { t, locale } = useI18n()
defineProps<{ label: string }>()
const from = defineModel<string>('from', { required: true })
const to = defineModel<string>('to', { required: true })

function date(value: string, fallback: string) {
  return value ? displayDate(value, locale.value as Locale) : t(fallback)
}
</script>

<template>
  <fieldset>
    <legend>{{ label }}</legend>
    <div class="range">
      <label>
        <input v-model="from" type="date" :max="to || '9999-12-31'" :aria-label="label + ' ' + t('from')">
        <span :class="{ placeholder: !from }" aria-hidden="true">{{ date(from, 'from') }}<CalendarDays :size="15" /></span>
      </label>
      <span aria-hidden="true">–</span>
      <label>
        <input v-model="to" type="date" max="9999-12-31" :min="from" :aria-label="label + ' ' + t('to')">
        <span :class="{ placeholder: !to }" aria-hidden="true">{{ date(to, 'to') }}<CalendarDays :size="15" /></span>
      </label>
    </div>
    <small v-if="to && from > to" role="alert">{{ t('reversed') }}</small>
  </fieldset>
</template>
