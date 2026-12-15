<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Pencil, RefreshCw } from '@lucide/vue'
import { api } from '../access/session'
import { useAction, useRead } from '../requests'
import Feedback from '../Feedback.vue'
import Editor from '../Editor.vue'
import { periods, validPolicy, type Policy, type Limit } from './model'

const emit = defineEmits<{ zone: [value: string] }>()
const { t } = useI18n()
const base = 'settings/retention'
const policy = useRead<Policy>(() => base)
watch(policy.data, p => { if (p) emit('zone', p.displayZone) })
const draft = ref<Policy>()
const planInput = ref('')
const plan = ref<number>()
const limit = useRead<Limit>(() => plan.value ? base + '/sources/' + plan.value : undefined)
const override = ref<Limit>()
const cleanup = ref(false)
const counts = ref<Record<string, number>>()
const saved = ref(false)
const { busy, error, run } = useAction()

function close() {
  error.value = ''
  draft.value = undefined
  override.value = undefined
  cleanup.value = false
}
function save() {
  const p = draft.value
  const source = override.value
  saved.value = false
  if (p && !validPolicy(p)) { error.value = 'retentionRange'; return }
  run(async () => {
    if (p) {
      policy.data.value = await api<Policy>(base, 'PUT', p)
    } else if (source) {
      limit.data.value = await api<Limit>(base + '/sources/' + source.planId, 'PUT',
        { days: source.days || null, version: source.version })
    } else if (cleanup.value) {
      counts.value = undefined
      counts.value = await api<Record<string, number>>(base + '/cleanup', 'POST')
    }
    saved.value = !cleanup.value
    close()
  })
}
</script>

<template>
  <section class="ops">
    <div class="section-head">
      <h2>{{ t('admin.retention') }}</h2>
      <button @click="policy.reload(); limit.reload(); saved = false"><RefreshCw :size="16" />{{ t('admin.refresh') }}</button>
    </div>
    <Feedback :error="policy.error.value" :pending="policy.pending.value" :retry="policy.reload" />
    <p v-if="saved" role="status">{{ t('admin.saved') }}</p>
    <div class="stack" v-if="policy.data.value">
      <section class="panel">
        <div class="row">
          <h3>{{ t('ops.defaults') }} · v{{ policy.data.value.version }}</h3>
          <button @click="draft = { ...policy.data.value }"><Pencil :size="16" />{{ t('admin.edit') }}</button>
        </div>
        <dl class="periods">
          <div v-for="key in periods" :key="key">
            <dt>{{ t('ops.' + key) }}</dt><dd>{{ t('ops.days', { n: policy.data.value[key] }) }}</dd>
          </div>
        </dl>
        <p>{{ t('ops.scheduleZone') }} · {{ policy.data.value.scheduleZone }} · 03:00</p>
        <p>{{ t('admin.displayZone') }} · {{ policy.data.value.displayZone }}</p>
      </section>
      <section class="panel stack">
        <h3>{{ t('ops.limit') }}</h3>
        <p>{{ t('ops.limitHint') }}</p>
        <form class="actions" @submit.prevent="plan = Number(planInput); limit.reload(); saved = false">
          <label>{{ t('src.plan') }} ID<input required type="number" min="1" v-model="planInput" @input="plan = undefined"></label>
          <button class="primary">{{ t('ops.lookup') }}</button>
        </form>
        <Feedback :pending="limit.pending.value" :error="limit.error.value" :retry="limit.reload" />
        <div class="row" v-if="limit.data.value">
          <strong>#{{ limit.data.value.planId }} · v{{ limit.data.value.version }} ·
            {{ limit.data.value.days == null ? t('ops.inherit') : t('ops.days', { n: limit.data.value.days }) }}</strong>
          <button @click="override = { ...limit.data.value }">{{ t('ops.editLimit') }}</button>
        </div>
      </section>
      <section class="panel stack">
        <h3>{{ t('ops.cleanup') }}</h3>
        <p>{{ t('ops.cleanupHint') }}</p>
        <div class="actions"><button class="caution" @click="cleanup = true">{{ t('ops.cleanup') }}</button></div>
        <template v-if="counts">
          <p role="status">{{ t('ops.finished') }}</p>
          <div class="row" v-for="(count, key) in counts" :key="key">{{ t('ops.' + key) }}<b>{{ count }}</b></div>
        </template>
      </section>
    </div>
    <Editor v-if="draft" :title="t('ops.defaults')" :busy="busy" :error="error" wide @save="save" @close="close">
      <p>{{ t('admin.retentionRange') }}</p>
      <div class="fields">
        <label v-for="key in periods" :key="key">{{ t('ops.' + key) }}
          <input required type="number" min="1" max="36500" v-model="draft[key]">
        </label>
        <label>{{ t('ops.scheduleZone') }}<input required list="zones" v-model.trim="draft.scheduleZone"></label>
        <label>{{ t('admin.displayZone') }}<input required list="zones" v-model.trim="draft.displayZone"></label>
      </div>
    </Editor>
    <Editor v-if="override" :title="t('ops.limit') + ' #' + override.planId" :busy="busy" :error="error" @save="save" @close="close">
      <label>{{ t('ops.limitDays') }}<input type="number" min="1" max="36500" v-model="override.days" :placeholder="t('ops.inherit')"></label>
      <p>{{ t('ops.limitHint') }}</p>
    </Editor>
    <Editor v-if="cleanup" :title="t('ops.cleanup')" :busy="busy" :error="error" @save="save" @close="close" :action="t('ops.execute')">
      <p>{{ t('ops.cleanupHint') }}</p>
      <label><input required type="checkbox">{{ t('ops.cleanupConfirm') }}</label>
    </Editor>
  </section>
</template>
