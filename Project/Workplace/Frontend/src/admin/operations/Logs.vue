<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { RefreshCw, Search, X } from '@lucide/vue'
import { adminTime } from '../../shared/dates'
import { useRead } from '../requests'
import Feedback from '../Feedback.vue'
import Reason from '../Reason.vue'
import Pager from './Pager.vue'
import { categories, clearedFilters, filters, logQuery, type Page, type Event } from './model'

const props = defineProps<{ plan?: number; zone: string }>()
const { t } = useI18n()
const page = ref(1)
const form = ref(filters(props.plan))
const query = ref(logQuery(form.value))
const invalid = ref(false)
const filtered = computed(() => Object.values(form.value).some(value => String(value).trim()))
// Only keep the plan label while its jump condition is still applied.
const jumpActive = computed(() => props.plan != null && form.value.targetId === String(props.plan))
const { data, pending, error, reload } = useRead<Page<Event>>(() =>
  'logs?page=' + page.value + '&size=20' + (query.value ? '&' + query.value : ''))
function search() {
  const { from, until } = form.value
  invalid.value = !!(from && until && from >= until)
  if (invalid.value) return
  query.value = logQuery(form.value)
  page.value = 1
  reload()
}
function clear() {
  form.value = clearedFilters()
  invalid.value = false
  search()
}
function details(value: string) {
  try { return JSON.stringify(JSON.parse(value), null, 2) } catch { return value }
}
</script>

<template>
  <section class="ops">
    <div class="section-head">
      <h2>{{ t('admin.logs') }}<span class="count" v-if="data">{{ data.total }}</span></h2>
      <button @click="reload"><RefreshCw :size="16" />{{ t('admin.refresh') }}</button>
    </div>
    <form class="stack panel" @submit.prevent="search">
      <div class="fields">
        <label>{{ t('ops.category') }}
          <select v-model="form.category">
            <option value="">{{ t('any') }}</option>
            <option v-for="category in categories" :key="category" :value="category">{{ t('ops.' + category) }}</option>
          </select>
        </label>
        <label>{{ t('ops.from') }}<input type="datetime-local" v-model="form.from"></label>
        <label>{{ t('ops.until') }}<input type="datetime-local" v-model="form.until"></label>
      </div>
      <details :open="jumpActive || filtered">
        <summary>{{ t('admin.advancedFilters') }}<template v-if="jumpActive"> · {{ t('src.plan') }} #{{ plan }}</template>{{ form.action || form.status || form.actorId || form.targetId ? ' •' : '' }}</summary>
        <div class="fields">
          <label>{{ t('ops.action') }}<input v-model.trim="form.action" pattern="[A-Za-z0-9_]{1,64}" placeholder="ONLINE_TEST"></label>
          <label>{{ t('ops.logStatus') }}<input v-model.trim="form.status" pattern="[a-zA-Z_]{1,32}" list="log-status" placeholder="SUCCESS"></label>
          <label>{{ t('ops.actor') }} ID<input v-model="form.actorId" type="number" min="1"></label>
          <label>{{ t('ops.target') }} ID<input v-model="form.targetId" type="number" min="1"></label>
        </div>
      </details>
      <datalist id="log-status"><option v-for="s in ['SUCCESS','FAILED','CANCELLED','SKIPPED','INTERRUPTED']" :key="s">{{ s }}</option></datalist>
      <p role="alert" v-if="invalid">{{ t('ops.range') }}</p>
      <div class="actions">
        <button class="primary"><Search :size="16" />{{ t('ops.search') }}</button>
        <button v-if="filtered" type="button" @click="clear"><X :size="16" />{{ t('ops.clearFilters') }}</button>
        <button type="button" @click="clear">{{ t('reset') }}</button>
      </div>
    </form>
    <Feedback :error="error" :pending="pending" :retry="reload" />
    <p v-if="data && !data.items.length" class="blank">{{ t('ops.empty') }}</p>
    <article v-for="row in data?.items" :key="row.category + row.id" class="record">
      <div>
        <strong>{{ t('ops.' + row.category) }} #{{ row.id }} · {{ row.action }} · {{ row.status }}</strong>
        <p>{{ adminTime(row.createdAt, zone) }} {{ zone }}
          <template v-if="row.actorId"> · {{ t('ops.actor') }} #{{ row.actorId }}</template>
          <template v-if="row.targetId"> · {{ t('ops.target') }} #{{ row.targetId }}</template>
          <template v-if="row.affected != null"> · {{ t('ops.affected') }} {{ row.affected }}</template>
        </p>
        <p v-if="row.phase || row.reason || row.requestId || row.httpStatus" class="log-meta">
          <span v-if="row.phase">{{ row.phase }}</span>
          <span v-if="row.reason"><Reason :code="row.reason" /></span>
          <span v-if="row.requestId">{{ t('src.request') }} #{{ row.requestId }}</span>
          <span v-if="row.httpStatus">HTTP {{ row.httpStatus }}</span>
        </p>
        <details v-if="row.details"><summary>{{ t('details') }}</summary><pre>{{ details(row.details) }}</pre></details>
      </div>
    </article>
    <Pager v-model="page" :total="data?.total" />
  </section>
</template>
