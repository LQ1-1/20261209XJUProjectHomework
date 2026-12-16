<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { RefreshCw } from '@lucide/vue'
import { api } from '../access/session'
import { useAction, useRead } from '../requests'
import Feedback from '../Feedback.vue'
import Editor from '../Editor.vue'

const { t } = useI18n()
const fields = ['percent', 'minimum', 'absolute'] as const
type Values = Record<typeof fields[number], number>
interface Policy { planId: number | null; version: number; values: Values | null; effective: Values }
const base = 'settings/missing'
const global = useRead<Policy>(() => base)
const plan = ref<number>()
const source = useRead<Policy>(() => plan.value ? base + '/sources/' + plan.value : undefined)
const input = ref('')
const editing = ref<{ planId: number | null; version: number; values: Values | null }>()
const saved = ref(false)
const { busy, error, run } = useAction()

function edit(row: Policy, inherit = false) {
  error.value = ''
  saved.value = false
  editing.value = { planId: row.planId, version: row.version, values: inherit ? null : { ...row.effective } }
}
function save() {
  const row = editing.value
  if (!row) return
  run(async () => {
    const url = row.planId ? base + '/sources/' + row.planId : base
    const updated = await api<Policy>(url, 'PUT', { version: row.version, values: row.values })
    if (row.planId) source.data.value = updated
    else { global.data.value = updated; source.reload() }
    saved.value = true
    editing.value = undefined
  })
}
</script>

<template>
  <section class="ops stack">
    <div class="section-head">
      <h2>{{ t('admin.missingPolicy') }}</h2>
      <button @click="global.reload(); source.reload(); saved = false"><RefreshCw :size="16" />{{ t('admin.refresh') }}</button>
    </div>
    <p>{{ t('ops.missingHelp') }}</p>
    <p v-if="saved" role="status">{{ t('admin.saved') }}</p>
    <template v-for="(resource,i) in [global, source]" :key="i">
      <form v-if="i" class="actions" @submit.prevent="plan = Number(input); source.reload(); saved = false">
        <label>{{ t('src.plan') }} ID<input type="number" required min="1" max="9007199254740991" v-model="input" @input="plan = undefined"></label>
        <button class="primary">{{ t('ops.lookup') }}</button>
      </form>
      <Feedback :pending="resource.pending.value" :error="resource.error.value" :retry="resource.reload" />
      <section v-if="resource.data.value" class="panel stack">
        <h3>{{ i ? t('src.plan') + ' #' + resource.data.value.planId : t('ops.globalLimits') }} · v{{ resource.data.value.version }}</h3>
        <p v-if="i">{{ t(resource.data.value.values ? 'ops.overridden' : 'ops.inherit') }}</p>
        <dl class="periods">
          <div v-for="key in fields" :key="key">
            <dt>{{ t('ops.' + key) }}</dt><dd>{{ resource.data.value.effective[key] }}{{ key === 'percent' ? '%' : '' }}</dd>
          </div>
        </dl>
        <div class="actions">
          <button @click="edit(resource.data.value)">{{ t(i ? 'ops.changeSource' : 'ops.changeGlobal') }}</button>
          <button v-if="i && resource.data.value.values" @click="edit(resource.data.value,true)">{{ t('ops.useGlobal') }}</button>
        </div>
      </section>
    </template>
    <Editor v-if="editing" :title="(editing.values ? t('admin.missingPolicy') : t('ops.useGlobal')) +
      (editing.planId ? ' #' + editing.planId : ' · ' + t('ops.globalLimits'))" :busy="busy" :error="error"
      @save="save" @close="editing = undefined">
      <template v-if="editing.values">
        <label v-for="key in fields" :key="key">{{ t('ops.' + key) }}
          <input type="number" min="1" :max="key === 'percent' ? 100 : 2147483647" step="1" required v-model="editing.values[key]">
        </label>
        <p>{{ t('ops.missingHelp') }}</p>
      </template>
      <p v-else>{{ t('ops.resetLimits') }}</p>
    </Editor>
  </section>
</template>
