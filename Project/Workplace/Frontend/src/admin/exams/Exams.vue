<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Pencil, Plus, RefreshCw } from '@lucide/vue'
import { scopes, statuses, type Query } from '../../public/filters/query'
import ResultPages from '../../public/exams/ResultPages.vue'
import Feedback from '../Feedback.vue'
import { useRead } from '../requests'
import ExamEditor from './ExamEditor.vue'
import type { Detail, Results } from './model'

const { t } = useI18n()
const page = ref(1)
const size = ref<Query['size']>(20)
const scope = ref('ALL')
const status = ref('')
const { data, error, pending, reload } = useRead<Results>(() =>
  'exams?sort=UPDATED_DESC&scope=' + scope.value + '&page=' + page.value + '&size=' + size.value +
  (status.value ? '&statuses=' + status.value : ''))
const editing = ref<number>()
const detail = useRead<Detail>(() => editing.value ? 'exams/' + editing.value : undefined)
const saved = ref<number>()
function open(id?: number) {
  editing.value = id
  saved.value = undefined
}
function finish(id: number) {
  editing.value = undefined
  saved.value = id
  page.value = 1
  reload()
}
</script>

<template>
  <div class="section-head">
    <h2>{{ t('admin.exams') }}<span v-if="data" class="count">{{ data.total }}</span></h2>
    <div class="actions">
      <button @click="reload"><RefreshCw :size="16" />{{ t('admin.refresh') }}</button>
      <button class="primary" @click="open(0)"><Plus :size="17" />{{ t('admin.newExam') }}</button>
    </div>
  </div>
  <div class="exam-filters">
    <label>{{ t('admin.scope') }}
      <select v-model="scope" @change="page = 1">
        <option v-for="s in scopes" :key="s" :value="s">{{ t('scope.' + s) }}</option>
      </select>
    </label>
    <label>{{ t('statuses') }}
      <select v-model="status" @change="page = 1">
        <option value="">{{ t('any') }}</option>
        <option v-for="s in statuses" :key="s" :value="s">{{ t('status.' + s) }}</option>
      </select>
    </label>
    <button v-if="scope !== 'ALL' || status" @click="scope = 'ALL'; status = ''; page = 1">{{ t('reset') }}</button>
  </div>
  <Feedback :error="error" :pending="pending" :retry="reload" />
  <Feedback :error="detail.error.value" :pending="detail.pending.value" :retry="detail.reload" />
  <p v-if="saved" role="status">#{{ saved }} · {{ t('admin.saved') }}</p>
  <div v-if="data && !data.items.length" class="blank">{{ t('noMatch') }}</div>
  <div v-for="{ exam, archived } in data?.items" :key="exam.id" class="record exam-row">
    <div>
      <strong>{{ exam.examName }} {{ exam.level }}</strong> <span class="exam-id">#{{ exam.id }}</span>
      <p>{{ exam.examDateStart }}<template v-if="exam.examDateEnd"> – {{ exam.examDateEnd }}</template>
        · {{ [exam.country, exam.city, exam.center].filter(Boolean).join(' / ') }}
      </p>
      <p class="exam-state">
        <span class="tag" :data-status="exam.status">{{ t('status.' + exam.status) }}</span>
        <span class="tag" :class="exam.published ? 'tag-published' : 'tag-muted'">{{ t(exam.published ? 'admin.published' : 'admin.hidden') }}</span>
        <span v-if="archived" class="tag tag-muted">{{ t('archived') }}</span>
      </p>
    </div>
    <button class="exam-edit" @click="open(exam.id)"><Pencil :size="16" />{{ t('admin.edit') }}</button>
  </div>
  <ResultPages v-if="data && data.total" :total="data.total" :page="page" :size="size"
    @page="page = $event" @size="size = $event; page = 1" />
  <ExamEditor v-if="editing === 0 || (editing && detail.data.value?.id === editing)"
    :detail="editing ? detail.data.value : undefined" @close="open()" @saved="finish" />
</template>
