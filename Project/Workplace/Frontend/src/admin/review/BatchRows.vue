<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { Row } from './model'
import Pager from '../operations/Pager.vue'

const props = defineProps<{ rows: Row[] }>()
const { t } = useI18n()
const page = ref(1)
const onlyIssues = ref(false)
const filtered = computed(() => onlyIssues.value ? props.rows.filter(r => !r.valid) : props.rows)
const shown = computed(() => filtered.value.slice((page.value - 1) * 20, page.value * 20))
</script>

<template>
  <section>
    <div class="section-head">
      <h2>{{ t('ops.incoming') }}<span class="count">{{ filtered.length }}</span></h2>
      <label v-if="rows.length > 1"><input type="checkbox" v-model="onlyIssues" @change="page = 1">{{ t('ops.issuesOnly') }}</label>
    </div>
    <details v-for="{ id, valid, data } in shown" :key="id" :open="rows.length === 1" class="entry">
      <summary>
        <strong :class="{ caution: !valid }">#{{ id }} · {{ t(valid ? 'ops.valid' : 'ops.issue') }}</strong>
        {{ [data.examName, data.levelName, data.examDateStart, data.examDateEnd, data.cityName, data.centerName].filter(Boolean).join(' · ') }}
      </summary>
      <p>{{ t('statuses') }} · {{ t('status.' + data.status) }}</p>
      <p v-if="data.issues.length" class="caution">{{ data.issues.join(' · ') }}</p>
      <p v-if="!data.windows.length">{{ t('noWindows') }}</p>
      <p v-for="(w, i) in data.windows" :key="i">
        {{ [w.slotKey, w.label, w.startDate || t('opening.' + w.openingMode), w.startTime?.slice(0, 5),
          w.timezone, t('method.' + w.method), w.address || t('addressUnknown')].filter(Boolean).join(' · ') }}
      </p>
    </details>
    <Pager v-model="page" :total="filtered.length" />
  </section>
</template>
