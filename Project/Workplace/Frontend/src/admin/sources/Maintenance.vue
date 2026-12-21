<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Plus, RefreshCw, Pencil } from '@lucide/vue'
import { api } from '../access/session'
import { display, type Place, type Catalog } from '../catalog/model'
import { useAction, useRead } from '../requests'
import Editor from '../Editor.vue'
import Feedback from '../Feedback.vue'
import DraftEditor from './DraftEditor.vue'
import PlanPanel from './PlanPanel.vue'
import { officialDirectory, type Plan, type Scope, type Template } from './model'

const emit = defineEmits<{ linked: [] }>()
const props = defineProps<{ initialPlan?: number | null; initialUrl?: string }>()

const { t, locale } = useI18n()
const countries = useRead<Place[]>(() => 'geography/countries')
const catalog = useRead<Catalog>(() => 'catalog/supported')
interface Upgrade { planId: number; templateId: string; currentVersion: number; availableVersion: number }
const upgrades = useRead<Upgrade[]>(() => 'sources/template-updates')
const jump = useAction()
const scopes = useRead<Scope[]>(() => 'sources/scopes')
const initial = useRead<Plan>(() => props.initialPlan ? 'sources/' + props.initialPlan : undefined)
const scopeId = ref<number>()
const planId = ref<number>()
const scope = computed(() => scopes.data.value?.find(s => s.id === scopeId.value))
const country = computed(() => countries.data.value?.find(c => c.id === scope.value?.countryId))
const directory = computed(() => {
  const catalogData = catalog.data.value
  const type = catalogData?.types.find(row => row.id === scope.value?.typeId)
  const brand = catalogData?.brands.find(row => row.id === type?.brandId)
  return officialDirectory(brand?.name, type?.name)
})
const plans = useRead<Plan[]>(() => scope.value && 'sources?scopeId=' + scope.value.id)
const templates = useRead<Template[]>(() => scope.value &&
  'sources/templates?countryId=' + scope.value.countryId + '&typeId=' + scope.value.typeId)
const resources = [initial, countries, catalog, scopes, plans, templates, upgrades]
const plan = computed(() => plans.data.value?.find(p => p.id === planId.value))
const newSource = ref(false)
const editing = ref<{ countryId: number | null; typeId: number | null; enabled: boolean; intervalDays: number; version?: number }>()
const { busy, error, run } = useAction()

watch(initial.data, row => {
  if (!row) return
  scopeId.value = row.scope.id
  planId.value = row.id
})
watch(scopes.data, rows => {
  if (props.initialPlan && !initial.data.value) return
  if (rows && !scope.value && !props.initialUrl) scopeId.value = rows[0]?.id
})
watch(plans.data, rows => {
  if (rows && !plan.value) planId.value = rows[0]?.id
})

function label(row: Scope) {
  const location = countries.data.value?.find(c => c.id === row.countryId)
  const exam = catalog.data.value?.types.find(type => type.id === row.typeId)
  return [location ? display(location, locale.value) : '#' + row.countryId, exam?.name || '#' + row.typeId,
    t('src.days', { n: row.intervalDays }), t(row.enabled ? 'admin.enabled' : 'admin.disabled')].join(' / ')
}
function edit(row?: Scope) {
  error.value = ''
  editing.value = row ? { countryId: row.countryId, typeId: row.typeId, enabled: row.enabled,
    intervalDays: row.intervalDays, version: row.version } :
    { countryId: null, typeId: catalog.data.value?.types[0]?.id ?? null, enabled: false, intervalDays: 7 }
}
function save() {
  run(async () => {
    const result = await api<Scope>('sources/scopes', 'PUT', editing.value)
    editing.value = undefined
    scopeId.value = result.id
    scopes.reload()
  })
}
function update(row: Plan) {
  if (row.scope.id !== scopeId.value) return
  if (plan.value?.ignoredVersion !== row.ignoredVersion || plan.value?.live?.input.templateVersion !== row.live?.input.templateVersion)
    upgrades.reload()
  plans.data.value = plans.data.value?.map(p => p.id === row.id ? row : p)
  if (row.scope.version !== scope.value?.version) scopes.reload()
}
function created(row: Plan) {
  newSource.value = false
  if (props.initialUrl && !props.initialPlan) emit('linked')
  planId.value = row.id
  plans.reload()
}
function selectUpgrade(id: number) {
  jump.run(async () => {
    const row = await api<Plan>('sources/' + id)
    planId.value = id
    scopeId.value = row.scope.id
    plans.reload()
  })
}
function refresh() {
  jump.error.value = ''
  upgrades.reload()
  countries.reload()
  catalog.reload()
  scopes.reload()
}
</script>

<template>
  <section class="sources">
    <div class="section-head">
      <h2>{{ t('admin.maintenance') }}</h2>
      <div class="actions">
        <button @click="refresh"><RefreshCw :size="16" />{{ t('admin.refresh') }}</button>
        <button class="primary" :disabled="!catalog.data.value || !countries.data.value || !scopes.data.value" @click="edit()">
          <Plus :size="16" />{{ t('src.addScope') }}
        </button>
      </div>
    </div>
    <p v-if="initialUrl && !initialPlan" class="lookup">{{ initialUrl }}</p>
    <Feedback v-for="(r,i) in resources" :key="i" :pending="r.pending.value" :error="r.error.value" :retry="r.reload" />
    <Feedback :pending="jump.busy.value" :error="jump.error.value" />
    <details v-if="upgrades.data.value?.length" class="upgrades">
      <summary>{{ t('src.updates') }} · {{ upgrades.data.value.length }}</summary>
      <button v-for="item in upgrades.data.value" :key="item.planId" :disabled="jump.busy.value" @click="selectUpgrade(item.planId)">
        #{{ item.planId }} · {{ item.templateId }} · v{{ item.currentVersion }} → v{{ item.availableVersion }}
      </button>
    </details>
    <p v-if="scopes.data.value?.length === 0" class="blank">{{ t('src.noScopes') }}</p>
    <div v-if="scopes.data.value?.length" class="selector">
      <label>{{ t('src.scope') }}
        <select v-model="scopeId" @change="planId = undefined">
          <option v-if="!scope" disabled :value="undefined">{{ t('admin.choose') }}</option>
          <option v-for="row in scopes.data.value" :key="row.id" :value="row.id">{{ label(row) }}</option>
        </select>
      </label>
      <button v-if="scope" @click="edit(scope)"><Pencil :size="16" />{{ t('src.editScope') }}</button>
    </div>
    <template v-if="scope && plans.data.value">
      <div class="selector">
        <label>{{ t('src.plan') }}
          <select v-model="planId" :disabled="!plans.data.value.length">
            <option v-if="!plans.data.value.length" :value="undefined">{{ t('src.noPlans') }}</option>
            <option v-for="row in plans.data.value" :key="row.id" :value="row.id">
              #{{ row.id }} · {{ row.live?.input.name || row.draft?.input.name || row.sourceUrl }}
              · {{ t(row.enabled ? 'admin.enabled' : 'admin.disabled') }}
              {{ row.draft ? ' · ' + t('src.draft') : '' }}
              {{ row.availableTemplate && row.live?.input.templateVersion && row.availableTemplate.version > row.live.input.templateVersion
                && row.ignoredVersion !== row.availableTemplate.version ? ' · ' + t('src.upgrade') : '' }}
            </option>
          </select>
        </label>
        <button :disabled="!country || !templates.data.value" @click="newSource = true"><Plus :size="16" />{{ t('src.addPlan') }}</button>
      </div>
      <div v-if="directory" class="lookup">
        <a :href="directory.url" target="_blank" rel="noopener noreferrer">{{ t('src.lookup.' + directory.mode) }} ↗</a>
        <p>{{ t('src.lookupHint') }}</p>
      </div>
      <p v-if="!plans.data.value.length && !templates.data.value?.length" class="blank">{{ t('src.noTemplates') }}</p>
      <PlanPanel v-if="plan && country" :key="plan.id" :plan="plan" :country="country.code!" :directory="directory"
        :templates="templates.data.value" @update="update" />
      <DraftEditor v-if="newSource && country && templates.data.value" :scope-id="scope.id" :initial-url="!initialPlan ? initialUrl : undefined" :country="country.code!" :directory="directory"
        :templates="templates.data.value" @close="newSource = false" @saved="created" />
    </template>
    <Editor v-if="editing" :busy="busy" :error="error" :title="t(editing.version == null ? 'src.addScope' : 'src.editScope')"
      @close="editing = undefined" @save="save">
      <label>{{ t('countryIds') }}
        <select required v-model="editing.countryId" :disabled="editing.version != null">
          <option disabled :value="null">{{ t('admin.choose') }}</option>
          <option v-for="row in countries.data.value?.filter(c => c.code !== 'CN')" :key="row.id" :value="row.id" :disabled="!row.enabled">{{ display(row, locale) }}</option>
        </select>
      </label>
      <label v-if="catalog.data.value?.types.length !== 1">{{ t('typeIds') }}
        <select required v-model="editing.typeId" :disabled="editing.version != null">
          <option disabled :value="null">{{ t('admin.choose') }}</option>
          <option v-for="row in catalog.data.value?.types" :key="row.id" :value="row.id"
            :disabled="!row.enabled || !catalog.data.value?.brands.find(b => b.id === row.brandId)?.enabled ||
              !catalog.data.value?.languages.find(l => l.id === row.languageId)?.enabled">{{ row.name }}</option>
        </select>
      </label>
      <label>{{ t('src.interval') }}<input type="number" required min="1" step="1" v-model="editing.intervalDays"></label>
      <label><input type="checkbox" v-model="editing.enabled">{{ t('src.scopeOn') }}</label>
      <p>{{ t('src.scopeHint') }}</p>
    </Editor>
  </section>
</template>
