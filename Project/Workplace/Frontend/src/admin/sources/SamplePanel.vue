<script setup lang="ts">
import { computed, ref } from 'vue'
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
  rows: {
    examName: string; levelName: string | null; examDateStart: string | null; examDateEnd: string | null
    cityName: string | null; centerName: string | null; issues: string[]
  }[]
}
const props = defineProps<{ plan: Plan; onlineAllowed: boolean }>()
const { t } = useI18n()
const { busy, error, run } = useAction()
const text = ref('')
const file = ref<HTMLInputElement>()
const picked = ref<File[]>([])
const maxPages = computed(() => Number(props.plan.draft?.settings.rules.maxPages ?? 1))
function selectFiles() {
  picked.value = Array.from(file.value?.files ?? [])
    .sort((a,b) => a.name.localeCompare(b.name, 'en', { numeric: true }))
}
const result = ref<Preview>()
const origin = ref('')
const base = 'sources/' + props.plan.id + '/sample'

function reset() {
  text.value = ''
  if (file.value) file.value.value = ''
  picked.value = []
}
function preview(action: '' | '/reparse' | '/online-preview') {
  const files = action ? [] : picked.value
  const data = action ? undefined : new Blob(files.length ? files : [text.value])
  const sizes = files.length > 1 ? '&pageSizes=' + files.map(f => f.size).join(',') : ''
  result.value = undefined
  origin.value = ''
  if (files.length > maxPages.value || files.some(f => !f.size)) { error.value = 'samplePages'; return }
  if (data && (!data.size || data.size > 2 * 1024 * 1024)) { error.value = 'sampleSize'; return }
  run(async () => {
    result.value = await api<Preview>(base + action + '?version=' + props.plan.version + sizes, 'POST', data)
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
      <label>{{ t('src.paste') }}<textarea v-model="text" :disabled="!!picked.length" rows="5" spellcheck="false" autocomplete="off"></textarea></label>
      <label>{{ t('src.file') }}<input ref="file" type="file" accept=".html,.htm,.json,.txt"
        :multiple="maxPages > 1" :disabled="!!text" @change="selectFiles"></label>
      <p v-if="maxPages > 1">{{ t('src.multiSample', { n: maxPages }) }}</p>
      <ol v-if="picked.length > 1"><li v-for="(item,i) in picked" :key="i">{{ item.name }}</li></ol>
      <div class="actions">
        <button class="primary" :disabled="!text.trim() && !picked.length" @click="preview('')">{{ t('src.parse') }}</button>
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
      <p v-if="result.failure" class="caution">
        <span v-if="result.failure === 'GOETHE_NO_SCHEDULE'">{{ t('src.noGoetheSchedule') }} </span>
        {{ result.failure }}
      </p>
      <p v-if="result.expiresAt">{{ t('src.cacheUntil') }} {{ adminTime(result.expiresAt, displayZone) }} {{ displayZone }}</p>
      <details v-for="(row, i) in result.rows" :key="i">
        <summary>{{ [row.examName, row.levelName, [row.examDateStart, row.examDateEnd].filter(Boolean).join(' – '),
          row.cityName, row.centerName, ...row.issues].filter(Boolean).join(' · ') }}</summary>
        <pre>{{ JSON.stringify(row, null, 2) }}</pre>
      </details>
    </div>
  </section>
</template>
