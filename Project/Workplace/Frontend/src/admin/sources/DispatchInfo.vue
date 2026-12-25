<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { useDisplayZone } from '../time'
import { adminTime } from '../../shared/dates'
import { remaining, type Dispatch } from './model'

defineProps<{ status: Dispatch; now: number }>()
const { t } = useI18n()
const { zone, options } = useDisplayZone()
const stamp = (value?: string | null) => value ? adminTime(value, zone.value) : '—'
const targets = ['collection', 'onlineTest'] as const
</script>

<template>
  <section class="stack">
    <div class="row">
      <h2>{{ t('src.schedule') }}</h2>
      <label>{{ t('admin.displayZone') }}
        <select v-model="zone"><option v-for="name in options" :key="name">{{ name }}</option></select>
      </label>
    </div>
    <div>
      <p v-if="!status.processorReady" class="caution">{{ t('admin.notReady') }}</p>
      <p v-if="status.state.schedule?.pausedReason" class="caution">
        {{ t('src.paused') }} · {{ status.state.schedule.pausedReason }}
      </p>
      <p>{{ t('src.lastRun') }} · {{ stamp(status.state.schedule?.lastSuccessAt) }}</p>
      <p>{{ t('src.nextRun') }} · {{ stamp(status.state.schedule?.nextRunAt) }}</p>
      <p>{{ t('src.failures') }} · {{ status.state.schedule?.consecutiveFailures ?? '—' }}</p>
    </div>
    <div class="pair">
      <section class="snapshot" v-for="key in targets" :key="key">
        <h3>{{ t(key === 'onlineTest' ? 'src.draftAccess' : 'src.liveAccess') }}</h3>
        <p v-if="status.state[key === 'onlineTest' ? 'onlineTestMode' : 'collectionMode'] === 'CHROME'">
          {{ t('src.chromeMode') }}
        </p>
        <p v-if="!status.state[key]">{{ t('src.noAccess') }}</p>
        <template v-else>
          <p>{{ t('src.attempt') }} · {{ stamp(status.state[key].lastAttemptAt) }}</p>
          <p>{{ t('src.success') }} · {{ stamp(status.state[key].lastSuccessAt) }}</p>
          <p>HTTP · {{ status.state[key].lastHttpStatus ?? '—' }}</p>
          <p>{{ t('src.allowed') }} · {{ stamp(status.state[key].nextAllowedAt) }}</p>
          <strong>{{ t('src.cooldown') }} · {{ remaining(status.state[key], now) || t('src.ended') }}</strong>
        </template>
      </section>
    </div>
    <div>
      <h3>{{ t('src.recent') }}</h3>
      <p v-if="!status.state.recent.length">{{ t('src.noTasks') }}</p>
      <div class="record" v-for="task in status.state.recent" :key="task.id">
        <div>
          <strong>#{{ task.id }} · {{ t('src.' + task.purpose) }} · {{ t('src.' + task.status) }}</strong>
          <p>{{ stamp(task.scheduledAt) }} → {{ stamp(task.finishedAt) }}</p>
          <p>{{ [task.phase, task.reason].filter(Boolean).join(' · ') }}</p>
          <p class="caution" v-if="task.reason === 'ACCESS_DENIED'">{{ t('src.fetchDenied') }}</p>
          <p class="caution" v-else-if="task.reason === 'BROWSER_UNAVAILABLE'">{{ t('src.browserUnavailable') }}</p>
          <p class="caution" v-else-if="task.reason === 'GOETHE_NO_SCHEDULE'">{{ t('src.noGoetheSchedule') }}</p>
          <p class="caution" v-else-if="task.reason === 'UNRESOLVED_LOCATION'">{{ t('src.checkLocation') }}</p>
          <p class="caution" v-else-if="task.reason === 'STRUCTURE_CHANGED'">{{ t('src.checkStructure') }}</p>
        </div>
        <p v-if="task.requestId">{{ t('src.request') }} #{{ task.requestId }}</p>
      </div>
    </div>
  </section>
</template>
