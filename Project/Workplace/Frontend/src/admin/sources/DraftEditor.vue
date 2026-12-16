<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { api } from '../access/session'
import { useAction } from '../requests'
import Editor from '../Editor.vue'
import Changes from './Changes.vue'
import { buildDraft, mergeSettings, requiredRules, ruleKeys, validUrl, type Directory, type Plan, type Settings, type Template } from './model'

const props = defineProps<{ scopeId: number; country: string; templates: Template[]; plan?: Plan; directory?: Directory }>()
const emit = defineEmits<{ saved: [value: Plan]; close: [] }>()
const { t } = useI18n()
const { busy, error, run } = useAction()
const original = props.plan?.draft ?? props.plan?.live
const version = props.plan?.version
const sourceUrl = ref(props.plan?.sourceUrl || '')
const name = ref(original?.input.name || '')
const remarks = ref(original?.input.remarks || '')
const selection = ref(props.templates.find(t => t.id === original?.input.templateId &&
  t.version === original.input.templateVersion)?.id ?? '')
const template = computed(() => props.templates.find(t => t.id === selection.value))
const settings = ref<Settings>(original ? mergeSettings(original.settings) : {
  requestUrl: '', countryFilter: props.country, format: 'HTML', datePattern: 'uuuu-MM-dd', timezone: null, rules: {},
})
settings.value.countryFilter = props.country
const labelMode = computed({
  get: () => settings.value.rules.examLabelMode || 'EXACT',
  set: (mode: string) => {
    if (mode === 'EXACT' && !template.value?.defaults.rules.examLabelMode) delete settings.value.rules.examLabelMode
    else settings.value.rules.examLabelMode = mode
  },
})
const optionalKeys = computed(() => [...new Set([...ruleKeys, ...Object.keys(settings.value.rules)])].filter(k => k !== 'examLabelMode' && !requiredRules.includes(k)))
const optional = ref(optionalKeys.value.some(k => settings.value.rules[k]))
function apply(merge: boolean) {
  if (!template.value) return
  settings.value = mergeSettings(template.value.defaults, merge ? original?.input.custom : null)
  settings.value.countryFilter = props.country
  optional.value = true
}
function submit() {
  const s = settings.value
  if (!validUrl(sourceUrl.value) || !validUrl(s.requestUrl)) { error.value = 'sourceUrl'; return }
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
    <label>{{ t('src.citation') }}<input type="url" v-model.trim="sourceUrl" :disabled="!!plan" required maxlength="1024"></label>
    <label>{{ t('src.template') }}
      <select v-model="selection" @change="apply(false)">
        <option value="">{{ t('src.custom') }}</option>
        <option v-for="row in templates" :key="row.id" :value="row.id">{{ row.id }} · v{{ row.version }}</option>
      </select>
    </label>
    <p v-if="original?.input.templateId && !selection">{{ t('src.detached') }}</p>
    <p v-else-if="!templates.length">{{ t('src.noTemplates') }}</p>
    <div v-if="template" class="actions">
      <button type="button" @click="apply(false)">{{ t('src.defaults') }}</button>
      <button v-if="original?.input.templateId === template.id" type="button" @click="apply(true)">{{ t('src.merge') }}</button>
    </div>
    <label>{{ t('src.requestUrl') }}<input type="url" v-model.trim="settings.requestUrl" required maxlength="1024"></label>
    <div class="fields">
      <label>{{ t('src.country') }}<input :value="settings.countryFilter" disabled></label>
      <label>{{ t('src.format') }}
        <select required v-model="settings.format">
          <option value="HTML">HTML</option><option value="JSON">JSON</option>
          <option v-if="settings.format === 'ADAPTER'" disabled>ADAPTER</option>
        </select>
      </label>
      <label>{{ t('src.pattern') }}<input v-model.trim="settings.datePattern" required maxlength="100"></label>
      <label>{{ t('src.zone') }}<input v-model.trim="settings.timezone" list="zones" maxlength="64"></label>
    </div>
    <h2>{{ t('src.rules') }}</h2>
    <p>{{ t(settings.format === 'HTML' ? 'src.html' : 'src.json') }} {{ t('src.ruleHint') }}</p>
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
    <details :open="optional">
      <summary>{{ t('src.moreRules') }}</summary>
      <div class="fields">
        <label v-for="key in optionalKeys" :key="key">{{ key }}
          <input v-model.trim="settings.rules[key]" maxlength="1024">
        </label>
      </div>
    </details>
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
