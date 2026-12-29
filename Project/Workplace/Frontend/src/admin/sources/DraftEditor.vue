<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { api } from '../access/session'
import { useAction } from '../requests'
import Editor from '../Editor.vue'
import Changes from './Changes.vue'
import { buildDraft, mergeSettings, requiredRules, ruleKeys, validUrl, type Directory, type Plan, type Settings, type Template } from './model'

const props = defineProps<{ initialUrl?: string; scopeId: number; country: string; templates: Template[]; plan?: Plan; directory?: Directory }>()
const emit = defineEmits<{ saved: [value: Plan]; close: [] }>()
const { t } = useI18n()
const { busy, error, run } = useAction()
const original = props.plan?.draft ?? props.plan?.live
const version = props.plan?.version
const sourceUrl = ref(props.plan?.sourceUrl || props.initialUrl || '')
const name = ref(original?.input.name || '')
const remarks = ref(original?.input.remarks || '')
const selection = ref(props.templates.find(t => t.id === original?.input.templateId &&
  t.version === original.input.templateVersion)?.id ?? '')
const template = computed(() => {
  const item = props.templates.find(t => t.id === selection.value)
  if (item?.defaults.rules.adapter !== 'GOETHE_DATES') return item
  return { ...item, defaults: { ...item.defaults, requestUrl: sourceUrl.value } }
})
const settings = ref<Settings>(original ? mergeSettings(original.settings) : {
  requestUrl: props.initialUrl || '', countryFilter: props.country, format: 'HTML', datePattern: 'uuuu-MM-dd', timezone: null, rules: {},
})
settings.value.countryFilter = props.country
watch(sourceUrl, (url, previous) => {
  if (settings.value.rules.adapter === 'GOETHE_DATES' ||
      (!props.plan && !template.value && settings.value.requestUrl === previous)) settings.value.requestUrl = url
})
const labelMode = computed({
  get: () => settings.value.rules.examLabelMode || 'EXACT',
  set: (mode: string) => {
    if (mode === 'EXACT' && !template.value?.defaults.rules.examLabelMode) delete settings.value.rules.examLabelMode
    else settings.value.rules.examLabelMode = mode
  },
})
const pageFields = ['pageParam', 'maxPages', 'pageNumber', 'pageCount']
const reserved = ['examLabelMode', 'adapter', 'adapterFormat', 'groups', ...pageFields]
const paged = ref(pageFields.some(key => settings.value.rules[key]))
function changePages() {
  const rules = settings.value.rules
  if (paged.value) {
    rules.pageParam = 'page'
    rules.maxPages = '5'
  } else {
    for (const key of pageFields) delete rules[key]
  }
}
function formatChanged() {
  const s = settings.value
  if (s.format === 'ADAPTER') s.rules.adapterFormat = 'HTML'
  else {
    delete s.rules.adapterFormat
    delete s.rules.groups
  }
}
const optionalKeys = computed(() => [...new Set([...ruleKeys, ...Object.keys(settings.value.rules)])].filter(k => !reserved.includes(k) && !requiredRules.includes(k)))
const optional = ref(optionalKeys.value.some(k => settings.value.rules[k]))
function apply(merge: boolean) {
  if (!template.value) {
    if (settings.value.rules.adapter) {
      settings.value = { ...settings.value, requestUrl: '', format: 'HTML', rules: {}, datePattern: 'uuuu-MM-dd' }
      paged.value = false
    }
    return
  }
  settings.value = mergeSettings(template.value.defaults, merge ? original?.input.custom : null)
  settings.value.countryFilter = props.country
  paged.value = pageFields.some(key => settings.value.rules[key])
  optional.value = true
}
function validPages(s: Settings) {
  const { pageParam, maxPages, total, complete } = s.rules
  if (!pageFields.every(key => s.rules[key]) || (!total && !complete) ||
      !pageParam || !/^[A-Za-z][A-Za-z0-9_-]{0,39}$/.test(pageParam) || !/^(?:[2-9]|10)$/.test(maxPages ?? '')) return false
  const query = new URL(s.requestUrl).search.slice(1)
  const parts = query.split('&')
  return !query.includes(';') && s.requestUrl.length < 1024 && parts.pop() === pageParam + '=1' &&
    parts.every(pair => {
      const key = pair.split('=')[0] ?? ''
      return /^[A-Za-z0-9_.-]+$/.test(key) && key.toLowerCase() !== pageParam.toLowerCase()
    })
}
function submit() {
  const s = settings.value
  if (!validUrl(sourceUrl.value) || !validUrl(s.requestUrl)) { error.value = 'sourceUrl'; return }
  if (paged.value && !validPages(s)) { error.value = 'pageRules'; return }
  if (!Object.values(s.rules).some(Boolean)) { error.value = 'needRule'; return }
  if (template.value && (Object.keys(template.value.defaults.rules).some(k => !s.rules[k]) ||
    (template.value.defaults.timezone && !s.timezone))) { error.value = 'inheritDefault'; return }
  const draft = buildDraft(name.value, remarks.value, s, template.value)
  run(async () => {
    const result = props.plan
      ? await api<Plan>('sources/' + props.plan.id + '/draft', 'PUT', { version, draft })
      : await api<Plan>('sources', 'POST', { scopeId: props.scopeId, sourceUrl: sourceUrl.value, draft })
    emit('saved', result)
  })
}
</script>

<template>
  <Editor :title="t(plan ? 'src.editDraft' : 'src.addPlan')" wide :busy="busy" :error="error"
    :action="t('src.saveDraft')" @close="emit('close')" @save="submit">
    <label>{{ t('admin.name') }}<input v-model.trim="name" required maxlength="160"></label>
    <label>{{ t('src.citation') }}<input type="url" v-model.trim="sourceUrl" :disabled="!!plan || !!initialUrl" required maxlength="1024"></label>
    <label>{{ t('src.template') }}
      <select v-model="selection" @change="apply(false)">
        <option value="">{{ t('src.custom') }}</option>
        <option v-for="row in templates" :key="row.id" :value="row.id">
          {{ row.defaults.rules.adapter === 'GOETHE_DATES' ? t('src.GOETHE_DATES') : row.id }} · v{{ row.version }}
        </option>
      </select>
    </label>
    <p v-if="original?.input.templateId && !selection">{{ t('src.detached') }}</p>
    <p v-else-if="!templates.length">{{ t('src.noTemplates') }}</p>
    <div v-if="template" class="actions">
      <button type="button" @click="apply(false)">{{ t('src.defaults') }}</button>
      <button v-if="original?.input.templateId === template.id" type="button" @click="apply(true)">{{ t('src.merge') }}</button>
    </div>
    <section v-if="settings.rules.adapter" class="snapshot">
      <strong>{{ t('src.' + settings.rules.adapter) }}</strong>
      <p>{{ settings.requestUrl }}</p>
      <p>{{ t('src.sgHint') }}</p>
      <p>{{ t('src.' + settings.rules.adapter + 'Hint') }}</p>
    </section>
    <template v-else>
    <label>{{ t('src.requestUrl') }}<input type="url" v-model.trim="settings.requestUrl" required maxlength="1024"></label>
    <div class="fields">
      <label>{{ t('src.country') }}<input :value="settings.countryFilter" disabled></label>
      <label>{{ t('src.format') }}
        <select required v-model="settings.format" @change="formatChanged">
          <option value="HTML">HTML</option><option value="JSON">JSON</option>
          <option value="ADAPTER">{{ t('src.grouped') }}</option>
        </select>
      </label>
      <label>{{ t('src.pattern') }}<input v-model.trim="settings.datePattern" required maxlength="100"></label>
      <label>{{ t('src.zone') }}<input v-model.trim="settings.timezone" list="zones" maxlength="64"></label>
    </div>
    <h2>{{ t('src.rules') }}</h2>
    <div v-if="settings.format === 'ADAPTER'" class="fields">
      <label>{{ t('src.groupFormat') }}
        <select v-model="settings.rules.adapterFormat" required><option>HTML</option><option>JSON</option></select>
      </label>
      <label>groups<input v-model.trim="settings.rules.groups" required maxlength="1024"></label>
      <p>{{ t('src.groupHint') }}</p>
    </div>
    <p>{{ t((settings.rules.adapterFormat || settings.format) === 'HTML' ? 'src.html' : 'src.json') }} {{ t('src.ruleHint') }}</p>
    <div class="fields">
      <label v-for="key in requiredRules" :key="key">{{ key }}
        <input v-model.trim="settings.rules[key]" maxlength="1024">
      </label>
    </div>
    <label v-if="directory || settings.rules.examLabelMode">{{ t('src.labelMode') }}
      <select v-model="labelMode">
        <option value="EXACT">{{ t('src.labelExact') }}</option>
        <option v-if="directory" :value="directory.mode">{{ t('src.labels.' + directory.mode) }}</option>
        <option v-if="labelMode !== 'EXACT' && labelMode !== directory?.mode" :value="labelMode" disabled>
          {{ labelMode }}
        </option>
      </select>
    </label>
    <label><input type="checkbox" v-model="paged" @change="changePages">{{ t('src.pages') }}</label>
    <template v-if="paged">
      <p>{{ t('src.pageHint') }}</p>
      <div class="fields">
        <label v-for="key in pageFields" :key="key">{{ t('src.' + key) }}
          <input v-model.trim="settings.rules[key]" required maxlength="1024">
        </label>
      </div>
    </template>
    <details :open="optional || paged">
      <summary>{{ t('src.moreRules') }}</summary>
      <div class="fields">
        <label v-for="key in optionalKeys" :key="key">{{ key }}
          <input v-model.trim="settings.rules[key]" maxlength="1024">
        </label>
      </div>
    </details>
    </template>
    <label>{{ t('src.notes') }}<input v-model.trim="remarks" maxlength="1000"></label>
    <details v-if="template">
      <summary>{{ t('src.overrides') }}</summary>
      <Changes :before="template.defaults" :after="settings" />
    </details>
    <details v-if="plan?.live">
      <summary>{{ t('src.diff') }}</summary>
      <Changes :before="plan.live.settings" :after="settings" />
    </details>
    <p>{{ t('src.draftHint') }}</p>
  </Editor>
</template>
