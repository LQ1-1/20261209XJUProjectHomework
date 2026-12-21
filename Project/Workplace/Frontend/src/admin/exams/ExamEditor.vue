<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import LocalField from './LocalField.vue'
import { Plus, X } from '@lucide/vue'
import { statuses } from '../../public/filters/query'
import { useDisplayZone } from '../time'
import { adminTime } from '../../shared/dates'
import { display, type Catalog, type Center, type Place } from '../catalog/model'
import { api } from '../access/session'
import { useAction, useRead } from '../requests'
import Editor from '../Editor.vue'
import Feedback from '../Feedback.vue'
import Windows from './Windows.vue'
import { emptyExam, payload, validate, type Detail, type Correction, type Revision } from './model'

const props = defineProps<{
  detail?: Detail
  correction?: Correction
}>()
const fromBatch = props.correction?.fromBatch
const emit = defineEmits<{ close: []; saved: [id: number] }>()
const { t, locale } = useI18n()
const { busy, error, run } = useAction()
const form = ref(props.correction?.initial ?? (props.detail ? structuredClone(props.detail.data) : emptyExam()))
const catalog = useRead<Catalog>(() => 'catalog/supported')
watch(catalog.data, value => {
  if (!form.value.typeId && value?.types.length === 1) form.value.typeId = value.types[0]!.id
})
const countries = useRead<Place[]>(() => 'geography/countries')
const cities = useRead<Place[]>(() => form.value.countryId ? 'geography/cities?countryId=' + form.value.countryId : undefined)
const centers = useRead<Center[]>(() => form.value.cityId ? 'geography/centers?cityId=' + form.value.cityId : undefined)
const directories = [catalog, countries, cities, centers]
const type = computed(() => catalog.data.value?.types.find(row => row.id === form.value.typeId))
const levels = computed(() => catalog.data.value?.levels.filter(l => type.value?.levelIds.includes(l.id)))
const zone = computed(() => centers.data.value?.find(c => c.id === form.value.centerId)?.timezone ??
  cities.data.value?.find(c => c.id === form.value.cityId)?.timezone)
const showHistory = ref(false)
const history = useRead<Revision[]>(() => showHistory.value && props.detail ? 'exams/' + props.detail.id + '/history' : undefined)
const { zone: displayZone, options } = useDisplayZone()
function snapshot(raw: string) {
  try { return JSON.stringify(JSON.parse(raw), null, 2) } catch { return raw }
}
function submit() {
  if (directories.some(d => d.error.value || d.pending.value)) {
    error.value = 'failed'
    return
  }
  if (props.correction?.unknownCity && !form.value.cityId) {
    error.value = 'unknownCity'
    return
  }
  const body = payload(form.value)
  error.value = validate(body, props.detail?.data)
  if (error.value) return
  run(async () => {
    if (props.correction) {
      await props.correction.submit(body)
      return
    }
    const saved = await api<Detail>(props.detail ? 'exams/' + props.detail.id : 'exams', props.detail ? 'PUT' : 'POST', body)
    emit('saved', saved.id)
  })
}
</script>

<template>
  <Editor :action="correction ? t('ops.correct') : undefined"
    :title="correction ? t('ops.correct') : detail ? t('admin.edit') + ' #' + detail.id : t('admin.newExam')" wide
    :busy="busy || directories.some(d => d.pending.value)" :error="error" @close="emit('close')" @save="submit">
    <slot />
    <Feedback v-for="(resource, i) in directories" :key="i" :error="resource.error.value" :retry="resource.reload" />
    <template v-if="detail">
      <div class="row">
        <p>{{ t('admin.' + detail.entryType) }} · v{{ detail.data.version }} · {{ adminTime(detail.updatedAt, displayZone) }} {{ displayZone }}</p>
        <button type="button" :aria-expanded="showHistory" @click="showHistory = !showHistory">{{ t('admin.history') }}</button>
      </div>
      <section v-if="showHistory">
        <label>{{ t('admin.displayZone') }}
          <select v-model="displayZone"><option v-for="name in options" :key="name">{{ name }}</option></select>
        </label>
        <Feedback :error="history.error.value" :pending="history.pending.value" :retry="history.reload" />
        <details v-for="r in history.data.value" :key="r.version">
          <summary>v{{ r.version }} · {{ adminTime(r.createdAt, displayZone) }} · {{ r.actorId ? '#' + r.actorId : t('admin.AUTOMATIC') }}</summary>
          <pre>{{ snapshot(r.snapshot) }}</pre>
        </details>
      </section>
    </template>
    <div class="fields">
      <label v-if="catalog.data.value?.types.length !== 1">{{ t('typeIds') }}
        <select required v-model="form.typeId" :disabled="!!detail || fromBatch" @change="form.levelId = null">
          <option disabled :value="null">{{ t('admin.choose') }}</option>
          <option v-for="row in catalog.data.value?.types" :value="row.id" :key="row.id"
            :disabled="!row.enabled || !catalog.data.value?.brands.find(b => b.id === row.brandId)?.enabled ||
              !catalog.data.value?.languages.find(l => l.id === row.languageId)?.enabled">{{ row.name }}</option>
        </select>
      </label>
      <label v-if="type?.levelIds.length">{{ t('levelIds') }}
        <select v-model="form.levelId" :disabled="!!detail" required>
          <option disabled :value="null">{{ t('admin.choose') }}</option>
          <option v-for="row in levels" :key="row.id" :value="row.id" :disabled="!row.enabled">{{ row.name }}</option>
        </select>
      </label>
      <label>{{ t('countryIds') }}
        <select required v-model="form.countryId" :disabled="!!detail || fromBatch" @change="form.cityId = form.centerId = form.parentSessionId = null">
          <option disabled :value="null">{{ t('admin.choose') }}</option>
          <option v-for="row in countries.data.value?.filter(c => c.code !== 'CN')" :key="row.id" :value="row.id" :disabled="!row.enabled">{{ display(row, locale) }}</option>
        </select>
      </label>
      <p v-if="correction?.unknownCity">{{ t('admin.unknownCity') }}</p>
      <label>{{ t('cityIds') }}
        <select v-model="form.cityId" :disabled="!form.countryId"
          @change="form.centerId = null; form.timezone = null; if (!form.cityId) form.parentSessionId = null">
          <option :value="null" :disabled="!!detail?.data.parentSessionId || correction?.unknownCity">{{ t('admin.national') }}</option>
          <option v-for="row in cities.data.value" :key="row.id" :value="row.id" :disabled="!row.enabled">{{ display(row, locale) }}</option>
        </select>
      </label>
      <template v-if="form.cityId">
        <label>{{ t('centerIds') }}
          <select v-model="form.centerId">
            <option :value="null">{{ t('unknown') }}</option>
            <option v-for="row in centers.data.value" :key="row.id" :value="row.id" :disabled="!row.enabled">{{ row.name }}</option>
          </select>
        </label>
        <label>{{ t('admin.parent') }}<input type="number" min="1" v-model="form.parentSessionId" :disabled="!!detail"></label>
        <label>{{ t('admin.zone') }}<input :value="zone" disabled></label>
      </template>
      <label v-else>{{ t('admin.zone') }}<input v-model.trim="form.timezone" list="zones" required placeholder="Europe/Berlin"></label>
      <label>{{ t('admin.start') }}<LocalField v-model="form.examDateStart" required min="1000-01-01" max="9998-12-31" /></label>
      <label>{{ t('admin.end') }}<LocalField v-model="form.examDateEnd" :min="form.examDateStart" max="9998-12-31" /></label>
      <label v-if="detail">{{ t('statuses') }}
        <select v-model="form.status">
          <option v-for="s in statuses" :key="s" :value="s">{{ t('status.' + s) }}</option>
        </select>
      </label>
    </div>
    <div class="row">
      <h2>{{ t('source') }}</h2>
      <button v-if="!fromBatch" type="button" :disabled="form.sourceUrls.length >= 50" @click="form.sourceUrls.push('')">
        <Plus :size="16" />{{ t('admin.addSource') }}
      </button>
    </div>
    <div v-for="(_, i) in form.sourceUrls" :key="i" class="row">
      <input v-model.trim="form.sourceUrls[i]" :readonly="fromBatch" :aria-label="t('source') + ' ' + (i+1)" type="url" required maxlength="1024" placeholder="https://">
      <button v-if="form.sourceUrls.length > 1" type="button" :aria-label="t('admin.remove') + ' ' + (i+1)"
        @click="form.sourceUrls.splice(i, 1)"><X :size="18" /></button>
    </div>
    <Windows v-model="form.windows" :from-batch="fromBatch" />
    <label><input type="checkbox" v-model="form.published" :disabled="fromBatch">{{ t('admin.publish') }}</label>
    <p>{{ t(fromBatch ? 'ops.batchCorrection' : 'admin.verify') }}</p>
  </Editor>
</template>
