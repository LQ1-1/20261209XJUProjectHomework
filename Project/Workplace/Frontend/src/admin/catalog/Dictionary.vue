<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Pencil, Plus, Trash2 } from '@lucide/vue'
import { api } from '../access/session'
import { useRead, useAction } from '../requests'
import Feedback from '../Feedback.vue'
import Editor from '../Editor.vue'
import AssociationPanel from './AssociationPanel.vue'
import { display, type Place, type Label, type Catalog, type Center, type ExamType, type Alias } from './model'

const props = defineProps<{ geography: boolean }>()
const { t, locale } = useI18n()
const geo = ['countries', 'cities', 'centers', 'aliases'] as const
const exams = ['types', 'brands', 'levels', 'languages'] as const
type Kind = typeof geo[number] | typeof exams[number]
type Row = Place | Label | ExamType | Center | Alias
const kind = ref<Kind>(props.geography ? 'countries' : 'types')
const country = ref<number | null>(null)
const city = ref<number | null>(null)
const needsCity = computed(() => kind.value === 'centers' || kind.value === 'aliases')
const catalog = useRead<Catalog>(() => props.geography ? undefined : 'catalog')
const countries = useRead<Place[]>(() => props.geography ? 'geography/countries' : undefined)
const cities = useRead<Place[]>(() => country.value ? 'geography/cities?countryId=' + country.value : undefined)
const aliasesPath = computed(() => 'geography/cities/' + city.value + '/aliases')
const children = useRead<(Center | Alias)[]>(() => !city.value || !needsCity.value ? undefined :
  kind.value === 'aliases' ? aliasesPath.value : 'geography/centers?cityId=' + city.value)
const resources = [catalog, countries, cities, children]
const ready = computed(() => kind.value === 'countries' || !props.geography || (country.value && (!needsCity.value || city.value)))
const search = ref('')
const saved = ref(false)
watch([kind, country, city], () => { search.value = ''; saved.value = false })
const rows = computed<Row[]>(() => {
  switch (kind.value) {
    case 'countries': return countries.data.value ?? []
    case 'cities': return cities.data.value ?? []
    case 'centers': case 'aliases': return children.data.value ?? []
    default: return catalog.data.value?.[kind.value] ?? []
  }
})
const shown = computed(() => rows.value.filter(row => {
  const terms = 'names' in row ? [row.code, ...Object.values(row.names)] : [row.name]
  return terms.join(' ').toLowerCase().includes(search.value.toLowerCase())
}))
const multilingual = computed(() => ['countries', 'cities', 'languages'].includes(kind.value))
const canCreate = computed(() => !['countries','languages'].includes(kind.value))
const names = ['en', 'zh', 'de', 'local'] as const
const { busy, error, run } = useAction()
function draft(row?: Row) {
  return {
    id: row?.id, version: row && 'version' in row ? row.version : undefined,
    enabled: row && 'enabled' in row ? row.enabled : true,
    name: row && 'name' in row ? row.name : '',
    names: row && 'names' in row ? { ...row.names } : { en: '', zh: '', de: '', local: '' },
    timezone: row && 'timezone' in row ? row.timezone : '',
    officialUrl: row && 'officialUrl' in row ? row.officialUrl : '',
    brandId: row && 'brandId' in row ? row.brandId : null,
    languageId: row && 'languageId' in row ? row.languageId : null,
    levelIds: row && 'levelIds' in row ? [...row.levelIds] : [] as number[],
  }
}
const form = ref<ReturnType<typeof draft>>()
function edit(row?: Row) {
  error.value = ''
  saved.value = false
  form.value = draft(row)
}
const removing = computed(() => kind.value === 'aliases' && !!form.value?.id)

function submit() {
  const item = form.value!
  const { id, name, version, enabled, timezone, officialUrl, brandId, languageId, levelIds } = item
  const base = { version, enabled }
  const named = { ...base, names: item.names }
  function payload() {
    switch (kind.value) {
      case 'aliases': return id ? undefined : { name }
      case 'countries': case 'languages': return named
      case 'cities': return { ...named, countryId: country.value, timezone }
      case 'centers': return { ...base, cityId: city.value, name, timezone, officialUrl: officialUrl || null }
      case 'types': return { ...base, name, brandId, languageId, levelIds }
      default: return { ...base, name }
    }
  }
  run(async () => {
    const path = kind.value === 'aliases' ? aliasesPath.value : (props.geography ? 'geography/' : 'catalog/') + kind.value
    await api(path + (id ? '/' + id : ''), removing.value ? 'DELETE' : id ? 'PUT' : 'POST', payload())
    form.value = undefined
    saved.value = true
    search.value = ''
    if (!props.geography) catalog.reload()
    else if (kind.value === 'countries') countries.reload()
    else if (kind.value === 'cities') cities.reload()
    else children.reload()
  })
}

// 考点–考试关联（F04/B02 交叉）：管理员维护公开考点查询所需的核验证据。
const associationCenter = ref<Center>()
function openAssociations(row: Center) {
  associationCenter.value = row
}
</script>

<template>
  <div class="section-head">
    <div class="actions tabs">
      <button v-for="key in geography ? geo : exams" :key="key" :aria-pressed="kind === key"
        @click="kind = key">{{ t('admin.' + key) }}</button>
    </div>
    <button v-if="canCreate" class="primary" :disabled="!ready || resources.some(r => r.pending.value || r.error.value)"
      @click="edit()"><Plus :size="17" />{{ t('admin.add') }}</button>
  </div>
  <div class="fields">
    <label v-if="geography && kind !== 'countries'">{{ t('countryIds') }}
      <select v-model="country" @change="city = null">
        <option :value="null">{{ t('admin.choose') }}</option>
        <option v-for="row in countries.data.value" :key="row.id" :value="row.id">{{ display(row, locale) }}</option>
      </select>
    </label>
    <label v-if="needsCity">{{ t('cityIds') }}
      <select v-model="city" :disabled="!country">
        <option :value="null">{{ t('admin.choose') }}</option>
        <option v-for="row in cities.data.value" :key="row.id" :value="row.id">{{ display(row, locale) }}</option>
      </select>
    </label>
    <label v-if="ready">{{ t('admin.search') }}<input v-model.trim="search" type="search"></label>
  </div>
  <Feedback v-for="(resource, i) in resources" :key="i" :error="resource.error.value"
    :pending="resource.pending.value" :retry="resource.reload" />
  <p v-if="saved" role="status">{{ t('admin.saved') }}</p>
  <p v-if="ready && !shown.length && !resources.some(r => r.pending.value || r.error.value)" class="blank">{{ t('noOptions') }}</p>
  <div class="record" v-for="row in shown" :key="row.id">
    <div>
      <strong>{{ 'names' in row ? display(row, locale) : row.name }}</strong>
      <p>#{{ row.id }}
        <template v-if="'enabled' in row"> · {{ t(row.enabled ? 'admin.enabled' : 'admin.disabled') }}</template>
        <template v-if="'timezone' in row && row.timezone"> · {{ row.timezone }}</template>
        <template v-if="'brandId' in row"> · {{ catalog.data.value?.brands.find(b => b.id === row.brandId)?.name }}</template>
      </p>
    </div>
    <button v-if="kind === 'aliases'" @click="edit(row)"><Trash2 :size="16" />{{ t('admin.delete') }}</button>
    <div v-else class="actions">
      <button v-if="kind === 'centers'" @click="openAssociations(row as Center)">
        {{ t('admin.examAssociations') }}
      </button>
      <button @click="edit(row)"><Pencil :size="16" />{{ t('admin.edit') }}</button>
    </div>
  </div>
  <Editor v-if="form" :title="t(removing ? 'admin.delete' : form.id ? 'admin.edit' : 'admin.add') + ' · ' + t('admin.' + kind)"
    :busy="busy" :error="error" :action="removing ? t('admin.delete') : undefined" @close="form = undefined" @save="submit">
    <strong v-if="removing">{{ form.name }}</strong>
    <div v-else-if="multilingual" class="fields">
      <label v-for="key in names" :key="key">{{ t('admin.' + key) }}
        <input v-model.trim="form.names[key]" :required="key === 'en'" maxlength="128">
      </label>
    </div>
    <label v-else>{{ t('admin.name') }}
      <input v-model.trim="form.name" required :maxlength="kind === 'levels' ? 64 : ['brands','aliases'].includes(kind) ? 128 : 200">
    </label>
    <label v-if="kind === 'centers'">{{ t('admin.website') }}<input v-model.trim="form.officialUrl" type="url" maxlength="1024"></label>
    <label v-if="kind === 'cities' || kind === 'centers'">{{ t('admin.zone') }}
      <input v-model.trim="form.timezone" required placeholder="Asia/Shanghai" list="zones">
    </label>
    <template v-if="kind === 'types' && catalog.data.value">
      <label>{{ t('brandIds') }}
        <select v-model="form.brandId" required>
          <option :value="null" disabled>{{ t('admin.choose') }}</option>
          <option v-for="b in catalog.data.value.brands" :key="b.id" :value="b.id">{{ b.name }}</option>
        </select>
      </label>
      <label>{{ t('languageIds') }}
        <select v-model="form.languageId" required>
          <option :value="null" disabled>{{ t('admin.choose') }}</option>
          <option v-for="l in catalog.data.value.languages" :key="l.id" :value="l.id">{{ display(l, locale) }}</option>
        </select>
      </label>
      <fieldset><legend>{{ t('admin.levelHint') }}</legend>
        <div class="actions"><label v-for="l in catalog.data.value.levels" :key="l.id">
          <input type="checkbox" v-model="form.levelIds" :value="l.id">{{ l.name }}
        </label></div>
      </fieldset>
    </template>
    <label v-if="kind !== 'aliases'"><input type="checkbox" v-model="form.enabled">{{ t('admin.enabled') }}</label>
  </Editor>
  <AssociationPanel v-if="associationCenter" :center="associationCenter"
    @close="associationCenter = undefined" />
</template>
