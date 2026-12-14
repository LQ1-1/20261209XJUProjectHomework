<script setup lang="ts">
import { computed, ref, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import { ChevronDown, CircleAlert, MapPin, ShieldCheck, Archive } from '@lucide/vue'
import { displayDate } from '../../shared/dates'
import type { Locale } from '../../shared/preferences'
import type { Directory } from '../filters/directory'
import { sourceState, type SessionCard } from './model'
import RegistrationDetails from './RegistrationDetails.vue'

const { t, locale } = useI18n()
const props = defineProps<{ card: SessionCard; directory: Directory }>()
const expanded = ref(false)
const id = useId()
const exam = computed(() => props.card.exam)
const freshness = computed(() => sourceState(props.card))
const active = computed(() => freshness.value !== 'archived' &&
  (exam.value.status === 'SCHEDULED' || exam.value.status === 'RESCHEDULED'))

function dateRange(start: string, end: string | null = null) {
  const lang = locale.value as Locale
  return displayDate(start, lang) + (end && end !== start ? ' – ' + displayDate(end, lang) : '')
}

function place(key: 'countryIds' | 'cityIds', id: number, fallback: string) {
  const item = props.directory[key].find(o => o.id === String(id))
  return item ? [item.name, item.local].filter(Boolean).join(' · ') : fallback
}
const location = computed(() => {
  const e = exam.value
  return [place('countryIds', e.countryId, e.country),
    e.cityId ? place('cityIds', e.cityId, e.city ?? '') : t('cityUnknown'), e.center]
    .filter(Boolean).join(' · ')
})
</script>

<template>
  <article class="exam-card" :aria-labelledby="id + '-title'">
    <div class="summary">
      <div class="card-title">
        <h2 :id="id + '-title'">{{ [exam.examName, exam.level].filter(Boolean).join(' ') }}</h2>
        <span class="exam-state" :class="exam.status">{{ t('status.' + exam.status) }}</span>
      </div>
      <p class="location"><MapPin :size="16" aria-hidden="true" />{{ location }}</p>
      <dl class="dates">
        <div>
          <dt>{{ t(exam.status === 'CANCELLED' ? 'originalDate' : 'examDate') }}</dt>
          <dd>{{ exam.status === 'POSTPONED' ? t('datePending') : dateRange(exam.examDateStart, exam.examDateEnd) }}</dd>
          <dd v-if="exam.status === 'POSTPONED'" class="original">
            {{ t('originalDate') }} · {{ dateRange(exam.examDateStart, exam.examDateEnd) }}
          </dd>
          <dd v-else-if="exam.status === 'RESCHEDULED' && exam.originalStart" class="original">
            {{ t('originalDate') }} · {{ dateRange(exam.originalStart, exam.originalEnd) }}
          </dd>
        </div>
        <div>
          <dt>{{ t('earliest') }}</dt>
          <dd>{{ exam.earliest ? dateRange(exam.earliest) : t('unknown') }}</dd>
        </div>
      </dl>
    </div>
    <div class="card-bar">
      <span class="freshness" :class="freshness">
        <ShieldCheck v-if="freshness === 'fresh'" :size="16" />
        <Archive v-else-if="freshness === 'archived'" :size="16" />
        <CircleAlert v-else :size="16" />
        {{ t(freshness) }}
      </span>
      <button :aria-controls="id" :aria-expanded="expanded" @click="expanded = !expanded">
        <span>{{ t('batchCount', card.windows.length) }}</span>
        {{ t(expanded ? 'collapse' : 'details') }}<ChevronDown :size="17" />
      </button>
    </div>
    <div :id="id" :hidden="!expanded">
      <RegistrationDetails v-if="expanded" :card="card" :active="active" />
    </div>
  </article>
</template>

<style scoped>
.exam-card {
  background: var(--field);
  border: 1px solid var(--line);
  margin-top: 18px;
  overflow-wrap: anywhere;
  container-type: inline-size;
}
.exam-card:has([aria-expanded=true]) { border-color: var(--ink); }
.summary { padding: 20px 24px; }
.card-title, .location, .exam-state, .card-bar, .freshness { display: flex; align-items: center; gap: 8px; }
.card-title, .card-bar { justify-content: space-between; }
.card-title h2 { display: block; font-size: 22px; line-height: 1.25; }
.exam-state { flex-shrink: 0; font-size: 13px; font-weight: 600; }
.exam-state::before { content: ''; width: 8px; height: 8px; background: var(--blue); border-radius: 50%; }
.CANCELLED::before { background: var(--red); }
.RESCHEDULED::before, .POSTPONED::before { background: #e8a300; }
.location { align-items: flex-start; color: var(--muted); margin-top: 7px; font-size: 14px; }
.location svg { margin-top: 2px; }
.dates { display: grid; grid-template-columns: 1fr 1fr; margin: 20px 0 0; }
.dates > div { padding-right: 18px; }
.dates > div + div { padding: 0 0 0 24px; border-left: 1px solid var(--line); }
dt, .original, .freshness { font-size: 13px; color: var(--muted); }
dd { margin: 4px 0 0; font-size: 20px; font-weight: 700; letter-spacing: -.03em; line-height: 1.3; text-wrap: balance; }
.dates > div:first-child dd:first-of-type { color: var(--blue); }
.original { margin-top: 5px; font-weight: 400; letter-spacing: normal; }
.card-bar { border-top: 1px solid var(--line); padding: 0 24px; flex-wrap: wrap; gap: 0 10px; }
.freshness { min-height: 40px; gap: 6px; }
.stale, .partlyStale, .pending { color: var(--warning); }
.card-bar button { margin-left: auto; min-height: 46px; font-weight: 600; font-size: 14px; }
.card-bar button span { margin-right: 5px; font-weight: 400; color: var(--muted); }
.card-bar button[aria-expanded=true] svg { transform: rotate(180deg); }
@container (max-width: 520px) {
  .summary { padding: 16px; }
  .card-title h2 { font-size: 19px; }
  .card-title { flex-wrap: wrap; }
  .dates { margin-top: 16px; }
  .dates > div { padding-right: 10px; }
  .dates > div + div { padding-left: 12px; }
  dd { font-size: 16px; }
  dt, .freshness, .card-bar button { font-size: 12px; }
  .card-bar { padding: 0 16px; }
}
</style>
