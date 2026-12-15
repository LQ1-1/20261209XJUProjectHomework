<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { api } from '../access/session'
import { useDisplayZone } from '../time'
import { adminTime } from '../../shared/dates'
import { useAction } from '../requests'
import Feedback from '../Feedback.vue'
import type { Plan } from './model'

interface Preview {
  complete: boolean
  failure: string | null
  total: number
  valid: number
  expiresAt: string | null
  rows: { examName: string; examDateStart: string | null; cityName: string | null; issues: string[] }[]
}
const props = defineProps<{ plan: Plan; onlineAllowed: boolean }>()
const { t } = useI18n()
const { busy, error, run } = useAction()
const text = ref('')
const file = ref<HTMLInputElement>()
const picked = ref<File>()
const result = ref<Preview>()
const origin = ref('')
const base = 'sources/' + props.plan.id + '/sample'

function reset() {
  text.value = ''
  if (file.value) file.value.value = ''
  picked.value = undefined
}
function preview(action: '' | '/reparse' | '/online-preview') {
  const data = action ? undefined : picked.value ?? new Blob([text.value])
  result.value = undefined
  origin.value = ''
  if (data && (!data.size || data.size > 2 * 1024 * 1024)) { error.value = 'sampleSize'; return }
  run(async () => {
    result.value = await api<Preview>(base + action + '?version=' + props.plan.version, 'POST', data)
    origin.value = action === '/online-preview' ? 'onlineCache' : 'manual'
    reset()
  })
}
function clear() {
  reset()
  result.value = undefined
  origin.value = ''
  run(async () => {
    await api(base, 'DELETE')
    origin.value = 'cleared'
  })
}
const { zone: displayZone } = useDisplayZone()
</script>

<template>
  <section class="stack">
    <p>{{ t('src.sampleHint') }}</p>
    <fieldset class="stack" :disabled="busy" v-if="plan.draft">
      <label>{{ t('src.paste') }}<textarea v-model="text" :disabled="!!picked" rows="5" spellcheck="false" autocomplete="off"></textarea></label>
      <label>{{ t('src.file') }}<input ref="file" type="file" accept=".html,.htm,.json,.txt"
        :disabled="!!text" @change="picked = file?.files?.[0]"></label>
      <div class="actions">
        <button class="primary" :disabled="!text.trim() && !picked" @click="preview('')">{{ t('src.parse') }}</button>
        <button @click="preview('/reparse')">{{ t('src.reparse') }}</button>
        <button :disabled="!onlineAllowed" @click="preview('/online-preview')">{{ t('src.onlineCache') }}</button>
      </div>
    </fieldset>
    <p v-else>{{ t('src.needDraft') }}</p>
    <div class="actions"><button :disabled="busy" @click="clear">{{ t('src.clearCache') }}</button></div>
    <Feedback :error="error === 'missing' ? 'cacheMissing' : error" :pending="busy" />
    <p v-if="origin" role="status">{{ t('src.' + origin) }}</p>
    <div v-if="result">
      <h2>{{ t(result.complete ? 'src.complete' : 'src.incomplete') }}</h2>
      <p>{{ t('src.counts', { n: result.total, valid: result.valid }) }}</p>
      <p v-if="result.failure" class="caution">{{ result.failure }}</p>
      <p v-if="result.expiresAt">{{ t('src.cacheUntil') }} {{ adminTime(result.expiresAt, displayZone) }} {{ displayZone }}</p>
      <details v-for="(row, i) in result.rows" :key="i">
        <summary>{{ [row.examName, row.examDateStart, row.cityName, ...row.issues].filter(Boolean).join(' · ') }}</summary>
        <pre>{{ JSON.stringify(row, null, 2) }}</pre>
      </details>
    </div>
  </section>
</template>
