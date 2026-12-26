<script setup lang="ts">
import { computed, ref, shallowRef } from 'vue'
import { useI18n } from 'vue-i18n'
import { adminTime } from '../../shared/dates'
import { api } from '../access/session'
import { useAction, useRead } from '../requests'
import Editor from '../Editor.vue'
import Feedback from '../Feedback.vue'
import Reason from '../Reason.vue'
import ExamEditor from '../exams/ExamEditor.vue'
import type { Detail, Correction, WindowInput } from '../exams/model'
import { display, type Catalog, type Center, type Place } from '../catalog/model'
import BatchRows from './BatchRows.vue'
import CurrentSession from './CurrentSession.vue'
import { reviewDifferences, type FieldDiff, type WindowDiff } from './differences'
import { actions, correctionDraft, decision, needsZone, type Action, type Preview, type Task } from './model'

const props = defineProps<{ preview: Preview; zone: string }>()
const emit = defineEmits<{ done: [task: Task] }>()
const { t, locale } = useI18n()
const { task, batch, current, rows, missingSessionIds, detailsExpired } = props.preview
const { busy, error, run } = useAction()
const action = ref<Action>()
const archiveZone = ref('')
const targetInput = ref<number | ''>('')
const targetId = ref<number>()
const target = useRead<Detail>(() => targetId.value ? 'exams/' + targetId.value : undefined)
const mismatch = computed(() => target.data.value && (target.data.value.data.typeId !== batch?.typeId ||
  target.data.value.data.countryId !== batch.countryId || target.data.value.data.levelId !== rows[0]?.data.levelId))
const stale = current && current.data.version !== task.businessVersion
const correction = shallowRef<Correction>()
const path = 'reviews/' + task.id + '/decision'

// Readable labels for place/level changes; fall back to IDs when a lookup fails.
const catalog = useRead<Catalog>(() => 'catalog/supported')
const cities = useRead<Place[]>(() => current?.data.countryId ? 'geography/cities?countryId=' + current.data.countryId : undefined)
const centers = useRead<Center[]>(() => current?.data.cityId ? 'geography/centers?cityId=' + current.data.cityId : undefined)
const diffs = computed(() => reviewDifferences(props.preview))

function placeName(rows: Place[] | undefined, id: number | null) {
  if (id == null) return t('admin.notSet')
  const row = rows?.find(item => item.id === id)
  return row ? display(row, locale.value) : '#' + id
}
function fieldLabel(item: FieldDiff) {
  const map = { examDateStart: 'admin.start', examDateEnd: 'admin.end', status: 'statuses',
    level: 'levelIds', city: 'cityIds', center: 'centerIds', source: 'source', published: 'admin.publish' }
  return t(map[item.field])
}
function fieldValue(item: FieldDiff, side: 'before' | 'after') {
  const value = item[side]
  if (item.field === 'status') return value ? t('status.' + value) : t('admin.notSet')
  if (item.field === 'source') return value || t('admin.notSet')
  if (item.field === 'examDateStart' || item.field === 'examDateEnd') return value || t('admin.notSet')
  if (item.field === 'level') return value == null ? t('admin.noLevel') : catalog.data.value?.levels.find(row => row.id === value)?.name || '#' + value
  if (item.field === 'city') return placeName(cities.data.value, value as number | null)
  if (item.field === 'center') {
    const row = centers.data.value?.find(item => item.id === value)
    return row?.name || (value == null ? t('admin.notSet') : '#' + value)
  }
  return String(value)
}
function windowSummary(window: WindowInput) {
  return [window.label, window.startDate || t('opening.' + window.openingMode), window.startTime?.slice(0, 5),
    window.method !== 'UNKNOWN' ? t('method.' + window.method) : null, window.address,
    window.inheritable ? t('admin.inherit') : null].filter(Boolean).join(' · ')
}
function windowLabel(diff: WindowDiff) {
  return t('ops.window.' + diff.change)
}

function choose(key: Action) {
  error.value = ''
  if (key === 'CORRECT') {
    const linked = target.data.value
    correction.value = {
      initial: correctionDraft(props.preview, linked), fromBatch: !!batch,
      unknownCity: rows[0]?.data.issues.includes('UNKNOWN_CITY') ?? false,
      submit: async data => {
        const body = decision(task, 'CORRECT', undefined, data, linked?.id)
        emit('done', await api<Task>(path, 'POST', body))
      },
    }
  } else action.value = key
}
function submit() {
  if (!action.value) return
  const body = decision(task, action.value, archiveZone.value)
  run(async () => { emit('done', await api<Task>(path, 'POST', body)) })
}
</script>

<template>
  <div class="stack">
    <section v-if="diffs" class="panel review-diff">
      <h3>{{ t('ops.diffTitle') }}</h3>
      <p v-if="diffs.newSession">{{ t('ops.diffNew', { count: diffs.incomingCount }) }}</p>
      <template v-else>
        <p v-if="!diffs.fields.length && !diffs.windows.length">{{ t('ops.diffSame') }}</p>
        <dl v-if="diffs.fields.length" class="diff-list">
          <div v-for="item in diffs.fields" :key="item.field" class="diff-row">
            <dt>{{ fieldLabel(item) }}</dt>
            <dd>
              <span class="diff-before">{{ fieldValue(item, 'before') }}</span>
              <span aria-hidden="true">→</span>
              <span class="diff-after">{{ fieldValue(item, 'after') }}</span>
            </dd>
          </div>
        </dl>
        <div v-if="diffs.windows.length" class="diff-windows">
          <h4>{{ t('windows') }}</h4>
          <div v-for="item in diffs.windows" :key="item.slotKey" class="diff-row">
            <span class="diff-key"><span class="tag">{{ windowLabel(item) }}</span> {{ item.slotKey }}</span>
            <div v-if="item.change === 'changed'" class="diff-values">
              <span class="diff-before">{{ item.before && windowSummary(item.before) }}</span>
              <span aria-hidden="true">→</span>
              <span class="diff-after">{{ item.after && windowSummary(item.after) }}</span>
            </div>
            <div v-else class="diff-values">
              <span :class="item.change === 'added' ? 'diff-after' : 'diff-before'">
                {{ windowSummary((item.after || item.before)!) }}
              </span>
            </div>
          </div>
        </div>
      </template>
    </section>
    <section class="panel">
      <h3>#{{ task.id }} · {{ t('ops.' + task.kind) }} · {{ t('ops.' + task.status) }}</h3>
      <p><Reason :code="task.reason" /> · {{ t('ops.versions', { task: task.version, business: task.businessVersion }) }}</p>
      <p v-if="task.result">{{ t('ops.result') }} · {{ task.result }}
        <template v-if="task.resolvedBy"> · {{ t('ops.actor') }} #{{ task.resolvedBy }}</template>
        <template v-if="task.resolvedAt"> · {{ adminTime(task.resolvedAt, zone) }} {{ zone }}</template>
      </p>
      <template v-if="batch">
        <p>{{ t('ops.batch') }} #{{ batch.id }} · {{ t('src.plan') }} #{{ batch.planId }} · {{ adminTime(batch.observedAt, zone) }} {{ zone }}</p>
        <p>{{ batch.url }}</p>
        <p>{{ t('ops.counts', { total: batch.total, valid: batch.valid, removed: batch.removedRows }) }}</p>
      </template>
      <p v-if="detailsExpired">{{ t('ops.expired') }}</p>
    </section>
    <CurrentSession v-if="current" :detail="current" />
    <p v-if="missingSessionIds.length" class="caution">{{ t('ops.missing') }} · {{ missingSessionIds.map(id => '#' + id).join(', ') }}</p>
    <BatchRows v-if="rows.length" :rows="rows" />
    <template v-if="task.status === 'PENDING'">
      <p v-if="stale" role="alert">{{ t('ops.stale') }}</p>
      <template v-else>
        <template v-if="task.kind === 'ANOMALY'">
          <p>{{ t('ops.linkHint') }}</p>
          <form class="actions" @submit.prevent="targetId = Number(targetInput); target.reload()">
            <label>{{ t('ops.targetSession') }}
              <input type="number" min="1" step="1" v-model="targetInput" @input="targetId = undefined">
            </label>
            <button :disabled="!targetInput">{{ t('ops.lookup') }}</button>
          </form>
          <Feedback :error="target.error.value" :pending="target.pending.value" :retry="target.reload" />
          <CurrentSession v-if="target.data.value" :detail="target.data.value" />
          <p v-if="mismatch" role="alert">{{ t('ops.mismatch') }}</p>
        </template>
        <div class="actions">
          <button v-for="key in actions(preview)" :key="key" :class="{ primary: key === 'APPROVE' }"
            :disabled="key === 'CORRECT' && targetInput !== '' && (!target.data.value || mismatch)"
            @click="choose(key)">{{ t('ops.' + key) }}</button>
        </div>
      </template>
    </template>
    <Editor v-if="action" :title="t('ops.' + task.kind) + ' #' + task.id" :action="t('ops.' + action)"
      :busy="busy" :error="error" @close="action = undefined" @save="submit">
      <p>{{ t('ops.confirm.' + task.kind + '.' + action) }}</p>
      <label v-if="action === 'APPROVE' && needsZone(preview)">{{ t('ops.archiveZone') }}
        <input v-model.trim="archiveZone" list="zones" required maxlength="64">
      </label>
    </Editor>
    <ExamEditor v-if="correction" :detail="target.data.value || current || undefined" :correction="correction"
      @close="correction = undefined">
      <strong>{{ t('ops.' + task.kind) }} #{{ task.id }}</strong>
      <details v-if="rows[0]">
        <summary>{{ t('ops.incoming') }}</summary>
        <pre>{{ JSON.stringify(rows[0].data, null, 2) }}</pre>
      </details>
      <label v-if="batch"><input type="checkbox" required>{{ t('ops.confirmData') }}</label>
    </ExamEditor>
  </div>
</template>
