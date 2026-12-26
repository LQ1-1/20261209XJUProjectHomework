<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ArrowUpRight, RefreshCw, X } from '@lucide/vue'
import { adminTime } from '../../shared/dates'
import { useRead } from '../requests'
import type { Kind } from '../review/model'
import Feedback from '../Feedback.vue'
import Reason from '../Reason.vue'
import Pager from './Pager.vue'
import { metrics, type Item, type Metric, type Page, type Summary } from './model'

const props = defineProps<{ summary: Summary; zone: string }>()
const emit = defineEmits<{ refresh: []; reviews: [kind: Kind]; logs: [plan?: number] }>()
const { t } = useI18n()
const selection = ref<Metric>()
const filter = ref('')
const page = ref(1)
const plans = computed(() => props.summary.plans.reduce((total, row) => total + row.count, 0))
const detail = useRead<Page<Item>>(() => selection.value && 'dashboard/' + selection.value.toUpperCase() +
  '?page=' + page.value + '&size=20' + (filter.value ? '&state=' + filter.value : ''))
function show(metric: Metric, state = '') {
  selection.value = metric
  page.value = 1
  filter.value = state
}
</script>

<template>
  <section class="ops">
    <div class="section-head">
      <h2>{{ t('admin.dashboard') }}</h2>
      <div class="actions">
        <p>{{ adminTime(summary.asOf, zone) }} {{ zone }}</p>
        <button @click="emit('refresh')"><RefreshCw :size="16" />{{ t('admin.refresh') }}</button>
      </div>
    </div>
    <div class="stack">
      <div class="columns">
        <section class="panel">
          <h3>{{ t('ops.pending') }}</h3>
          <p v-if="!summary.pending.length">{{ t('ops.noTasks') }}</p>
          <button class="summary-link" v-for="row in summary.pending" :key="row.key" @click="emit('reviews', row.key)">
            {{ t('ops.' + row.key) }}<b>{{ row.count }}</b>
          </button>
        </section>
        <section class="panel">
          <h3>{{ t('ops.exceptions') }}</h3>
          <p v-if="!summary.exceptions.length">{{ t('ops.noExceptions') }}</p>
          <div v-for="run in summary.exceptions.slice(0, 3)" :key="run.id" class="record">
            <div>
              <button @click="emit('logs', run.planId)">{{ t('src.plan') }} #{{ run.planId }} · {{ t('src.' + run.status) }}
                <ArrowUpRight :size="16" /></button>
              <p>#{{ run.id }} · {{ adminTime(run.createdAt, zone) }} <template v-if="run.httpStatus">· HTTP {{ run.httpStatus }}</template>
                <template v-if="run.reason"> · <Reason :code="run.reason" /></template>
              </p>
            </div>
          </div>
          <button v-if="summary.exceptions.length" class="log-link" @click="emit('logs', summary.exceptions[0]?.planId)">
            {{ t('ops.viewLogs') }}<ArrowUpRight :size="15" />
          </button>
        </section>
      </div>
      <div class="metrics">
        <button v-for="key in metrics" :key="key" :aria-pressed="selection === key" @click="show(key)">
          {{ t('ops.' + key) }}<ArrowUpRight :size="17" /><strong>{{ summary[key] }}</strong>
        </button>
      </div>
      <section v-if="selection" class="panel detail">
        <div class="row">
          <h3>{{ t('ops.' + selection) }}{{ filter ? ' · ' + t('ops.plan.' + filter) : '' }}
            <span class="count" v-if="detail.data.value">{{ detail.data.value.total }}</span>
          </h3>
          <button :aria-label="t('close')" @click="selection = undefined"><X :size="19" /></button>
        </div>
        <Feedback :pending="detail.pending.value" :error="detail.error.value" :retry="detail.reload" />
        <p v-if="!detail.data.value?.items.length && detail.data.value">{{ t('ops.empty') }}</p>
        <div class="record" v-for="item in detail.data.value?.items" :key="item.id">
          <div>
            <strong>#{{ item.id }} · {{ item.label }}</strong>
            <p v-if="item.state">{{ t((selection === 'plans' ? 'ops.plan.' : 'status.') + item.state) }}</p>
            <p v-if="item.nextRunAt">{{ t('src.nextRun') }} · {{ adminTime(item.nextRunAt, zone) }}</p>
          </div>
          <button v-if="selection === 'plans'" @click="emit('logs', item.id)">{{ t('ops.planLogs') }}</button>
        </div>
        <Pager v-model="page" :total="detail.data.value?.total" />
      </section>
      <div class="columns">
        <section class="panel">
          <h3>{{ t('ops.plans') }}</h3>
          <button class="summary-link" @click="show('plans')">{{ t('scope.ALL') }}<b>{{ plans }}</b></button>
          <button class="summary-link" v-for="row in summary.plans" :key="row.key" @click="show('plans', row.key)">
            {{ t('ops.plan.' + row.key) }}<b>{{ row.count }}</b>
          </button>
        </section>
        <details class="panel">
          <summary>{{ t('ops.recent') }}</summary>
          <p v-if="!summary.recent.length">{{ t('ops.empty') }}</p>
          <div v-for="run in summary.recent" :key="run.id" class="record">
            <div>
              <button @click="emit('logs', run.planId)">{{ t('src.plan') }} #{{ run.planId }} · {{ t('src.' + run.status) }}
                <ArrowUpRight :size="16" /></button>
              <p>#{{ run.id }} · {{ adminTime(run.createdAt, zone) }} <template v-if="run.httpStatus">· HTTP {{ run.httpStatus }}</template></p>
              <p v-if="run.reason"><Reason :code="run.reason" /></p>
            </div>
          </div>
        </details>
      </div>
    </div>
  </section>
</template>
