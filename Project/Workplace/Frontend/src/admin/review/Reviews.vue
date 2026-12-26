<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ArrowLeft, RefreshCw } from '@lucide/vue'
import { adminTime } from '../../shared/dates'
import { useRead } from '../requests'
import Feedback from '../Feedback.vue'
import Pager from '../operations/Pager.vue'
import Reason from '../Reason.vue'
import ReviewDetail from './ReviewDetail.vue'
import { kinds, states, type Kind, type Task, type Preview } from './model'

const props = defineProps<{ initial?: Kind; zone: string }>()
const { t } = useI18n()
const status = ref('PENDING')
const kind = ref(props.initial || '')
const page = ref(1)
const selected = ref<number>()
const processed = ref<number>()
const list = useRead<Task[]>(() => 'reviews?status=' + status.value + (kind.value ? '&kind=' + kind.value : '') +
  '&page=' + page.value + '&size=20')
const detail = useRead<Preview>(() => selected.value ? 'reviews/' + selected.value : undefined)
function done(task: Task) {
  selected.value = undefined
  processed.value = task.id
  list.reload()
}
function reset() { page.value = 1; processed.value = undefined }
</script>

<template>
  <section class="ops">
    <div class="section-head">
      <h2>{{ t('admin.reviews') }}</h2>
      <div class="actions">
        <button v-if="selected" @click="selected = undefined"><ArrowLeft :size="16" />{{ t('ops.back') }}</button>
        <button @click="selected ? detail.reload() : list.reload()"><RefreshCw :size="16" />{{ t('admin.refresh') }}</button>
      </div>
    </div>
    <template v-if="selected">
      <Feedback :error="detail.error.value" :pending="detail.pending.value" :retry="detail.reload" />
      <ReviewDetail v-if="detail.data.value" :preview="detail.data.value" :zone="zone" @done="done" />
    </template>
    <template v-else>
      <div class="fields">
        <label>{{ t('ops.state') }}
          <select v-model="status" @change="reset">
            <option v-for="key in states" :key="key" :value="key">{{ t('ops.' + key) }}</option>
          </select>
        </label>
        <label>{{ t('ops.kind') }}
          <select v-model="kind" @change="reset">
            <option value="">{{ t('any') }}</option>
            <option v-for="key in kinds" :key="key" :value="key">{{ t('ops.' + key) }}</option>
          </select>
        </label>
      </div>
      <p role="status" v-if="processed">{{ t('ops.done', { id: processed }) }}</p>
      <Feedback :error="list.error.value" :pending="list.pending.value" :retry="list.reload" />
      <p v-if="list.data.value?.length === 0" class="blank">{{ t('ops.noTasks') }}</p>
      <div v-for="row in list.data.value" :key="row.id" class="record">
        <div>
          <strong>{{ t('ops.' + row.kind) }} · #{{ row.id }}</strong>
          <p v-if="row.summary">{{ row.summary }}</p>
          <p><Reason :code="row.reason" /> · {{ adminTime(row.updatedAt, zone) }} {{ zone }}</p>
          <p v-if="row.result">{{ t('ops.result') }} · {{ row.result }}</p>
        </div>
        <button @click="selected = row.id; processed = undefined">{{ t('details') }}</button>
      </div>
      <Pager v-model="page" :next="list.data.value?.length === 20" />
    </template>
  </section>
</template>
