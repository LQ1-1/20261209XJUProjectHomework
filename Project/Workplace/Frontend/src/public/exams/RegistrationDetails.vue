<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { ExternalLink, Check } from '@lucide/vue'
import { displayDate, registrationStart } from '../../shared/dates'
import type { Locale } from '../../shared/preferences'
import { registrationLink, webLink, type SessionCard } from './model'

const { t, locale } = useI18n()
const props = defineProps<{ card: SessionCard; active: boolean }>()
const archived = computed(() => props.card.archived || props.card.freshness === 'ARCHIVED')
const batches = computed(() => props.card.windows.map(batch => ({
  ...batch,
  href: props.active ? registrationLink(batch.method, batch.address) : null,
  start: batch.startDate
    ? registrationStart(batch.startDate, batch.startTime, locale.value as Locale)
    : t('opening.' + batch.openingMode),
})))
const sources = computed(() => props.card.sources.map(source => ({
  ...source, link: webLink(source.url),
})))

function verifiedAt(instant: string) {
  const iso = new Date(instant).toISOString()
  return displayDate(iso.slice(0, 10), locale.value as Locale) + ' ' + iso.slice(11, 16) + ' UTC'
}
</script>

<template>
  <div class="details">
    <h3>{{ t('windows') }}</h3>
    <p v-if="!batches.length" class="hint">{{ t('noWindows') }}</p>
    <p v-else class="hint">{{ t(active ? 'registrationNote' : 'historicalNote') }}</p>
    <ul class="batches">
      <li v-for="batch in batches" :key="batch.slotKey" :class="{ matched: batch.matched }">
        <div class="batch-name">
          <strong>{{ batch.label }}</strong>
          <span v-if="batch.matched" class="match"><Check :size="13" />{{ t('matched') }}</span>
          <span v-if="batch.inherited" class="inherited">{{ t('inherited') }}</span>
        </div>
        <div class="batch-info">
          <div>
            <span>{{ t('registrationDate') }}</span>
            <p>{{ batch.start }}</p>
            <span v-if="batch.startTime">{{ batch.timezone || t('zoneUnknown') }}</span>
          </div>
          <div>
            <span>{{ t('method.' + batch.method) }}</span>
            <p v-if="!batch.address">{{ t('addressUnknown') }}</p>
            <a v-else-if="batch.href && batch.method === 'ONLINE'" :href="batch.href"
              target="_blank" rel="noopener noreferrer">
              {{ t('registrationSite') }} · {{ webLink(batch.href)?.host }} <ExternalLink :size="14" />
            </a>
            <a v-else-if="batch.href" :href="batch.href">{{ batch.address }}</a>
            <p v-else>{{ batch.address }}</p>
          </div>
        </div>
      </li>
    </ul>
    <h3>{{ t('source') }}</h3>
    <p v-if="!sources.length" class="hint">{{ t('noSources') }}</p>
    <ul class="sources">
      <li v-for="source in sources" :key="source.url">
        <a v-if="source.link" :href="source.link.href" target="_blank" rel="noopener noreferrer">
          {{ source.link.host + source.link.pathname + source.link.search + source.link.hash }}
          <ExternalLink :size="14" />
        </a>
        <span v-else>{{ t('unavailableLink') }}</span>
        <div class="verification">
          <span :class="{ outdated: source.stale && !archived }">
            {{ t(archived ? 'archived' : source.stale ? 'stale' : 'fresh') }}
          </span>
          <span v-if="source.lastVerifiedAt">{{ t('verified') }}
            <time :datetime="source.lastVerifiedAt">{{ verifiedAt(source.lastVerifiedAt) }}</time>
          </span>
        </div>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.details { border-top: 1px solid var(--line); padding: 18px 24px 22px; }
h3 { margin: 0; font-size: 16px; }
.hint, .inherited, .verification, .batch-info span { font-size: 13px; color: var(--muted); }
.hint { margin-top: 5px; }
ul { padding: 0; margin: 0; list-style: none; }
.batches { margin: 14px 0 22px; }
.batches li { border: 1px solid var(--line); padding: 14px 16px; }
.batches li + li { margin-top: 10px; }
.batches .matched { background: light-dark(#fff8df, #332e1d); border-left: 4px solid #f0b50f; padding-left: 13px; }
.batch-name, .match, .verification { display: flex; align-items: center; gap: 9px; flex-wrap: wrap; }
.batch-name { font-size: 15px; }
.match { background: #ffcb3d; color: #191a1b; font-size: 12px; gap: 3px; padding: 1px 6px; font-weight: 600; }
.batch-info { margin-top: 10px; display: grid; grid-template-columns: 1fr 1fr; gap: 10px 20px; }
.batch-info span { display: block; }
.batch-info p, a { font-size: 14px; font-weight: 500; margin-top: 3px; white-space: pre-line; }
a { display: inline-flex; max-width: 100%; align-items: center; gap: 5px; text-underline-offset: 3px; }
.sources li { padding-top: 9px; }
.sources li + li { margin-top: 12px; border-top: 1px solid var(--line); }
.outdated { color: var(--warning); }
.verification { margin-top: 4px; gap: 2px 12px; }
@container (max-width: 520px) {
  .details { padding: 16px; }
  .batch-info { grid-template-columns: 1fr; }
}
</style>
