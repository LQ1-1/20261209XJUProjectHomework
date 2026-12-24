<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { ExternalLink, MapPin, ShieldCheck } from '@lucide/vue'
import { displayDate } from '../../shared/dates'
import type { Locale } from '../../shared/preferences'
import { webLink } from '../exams/model'
import { centerSessionsHref, type CenterItem, type TurnQuery } from './model'

const { t, locale } = useI18n()
const props = defineProps<{ item: CenterItem; query: TurnQuery | null | undefined }>()

const official = computed(() => props.item.officialUrl ? webLink(props.item.officialUrl) : null)
const evidenceLink = computed(() => props.item.evidence?.sourceUrl ? webLink(props.item.evidence.sourceUrl) : null)
const evidenceDate = computed(() => {
  const value = props.item.evidence?.verifiedAt
  if (!value) return ''
  const date = new Date(value)
  if (!Number.isFinite(date.valueOf())) return ''
  return displayDate(date.toISOString().slice(0, 10), locale.value as Locale)
})
// 所选日期无场次但其他日期有当前场次时，入口去掉日期条件；有匹配场次时保留当前条件。
const sessionsHref = computed(() => centerSessionsHref(props.query, props.item, {
  keepDates: props.item.sessionAvailability === 'HAS_MATCHING_SESSIONS',
}))
const statusKey = computed(() => {
  switch (props.item.sessionAvailability) {
    case 'HAS_MATCHING_SESSIONS': return 'matching'
    case 'NO_SESSIONS_IN_RANGE': return 'noRange'
    default: return 'noCurrent'
  }
})
</script>

<template>
  <article class="center-card">
    <div class="center-head">
      <h3>{{ item.name }}</h3>
      <span class="center-status" :class="statusKey">{{ t('rezeption.center.' + statusKey) }}</span>
    </div>
    <p class="center-place"><MapPin :size="15" aria-hidden="true" />{{ [item.cityName, item.countryName].filter(Boolean).join(' · ') }}</p>
    <div class="center-links">
      <a v-if="sessionsHref && item.sessionAvailability !== 'NO_CURRENT_SESSIONS'" :href="sessionsHref">
        {{ t('rezeption.center.sessions') }}
      </a>
      <a v-if="official" :href="official.href" target="_blank" rel="noopener noreferrer">
        {{ t('rezeption.center.official') }} · {{ official.host }}<ExternalLink :size="13" />
      </a>
      <a v-if="evidenceLink" :href="evidenceLink.href" target="_blank" rel="noopener noreferrer" class="evidence">
        <ShieldCheck :size="14" aria-hidden="true" />
        {{ t('rezeption.center.evidence') }}
        <template v-if="evidenceDate">· {{ t('rezeption.center.verified', { date: evidenceDate }) }}</template>
        <ExternalLink :size="13" />
      </a>
      <span v-else-if="evidenceDate" class="evidence">
        <ShieldCheck :size="14" aria-hidden="true" />
        {{ t('rezeption.center.verified', { date: evidenceDate }) }}
      </span>
    </div>
  </article>
</template>

<style scoped>
.center-card {
  background: var(--field);
  border: 1px solid var(--line);
  padding: 16px 18px;
  overflow-wrap: anywhere;
}
.center-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
h3 { margin: 0; font-size: 18px; line-height: 1.3; }
.center-status { flex-shrink: 0; font-size: 12px; font-weight: 600; padding: 2px 8px; border: 1px solid var(--line); }
.center-status.matching { color: var(--blue); border-color: var(--blue); }
.center-status.noRange, .center-status.noCurrent { color: var(--muted); }
.center-place { display: flex; align-items: center; gap: 6px; color: var(--muted); font-size: 14px; margin-top: 6px; }
.center-links { display: flex; flex-wrap: wrap; gap: 8px 18px; margin-top: 12px; font-size: 14px; }
.center-links a, .center-links .evidence { display: inline-flex; align-items: center; gap: 5px; text-underline-offset: 3px; }
.center-links .evidence { color: var(--muted); }
</style>
