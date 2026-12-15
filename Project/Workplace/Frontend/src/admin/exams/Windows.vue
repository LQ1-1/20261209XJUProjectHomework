<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import LocalField from './LocalField.vue'
import { Plus } from '@lucide/vue'
import { emptyWindow, type WindowInput } from './model'

const { t } = useI18n()
defineProps<{ fromBatch?: boolean }>()
const windows = defineModel<WindowInput[]>({ required: true })
const modes = ['FIXED_DATE', 'NOT_ANNOUNCED', 'ROLLING', 'ALREADY_OPEN', 'CONTACT_CENTER', 'UNKNOWN']
const methods = ['ONLINE', 'EMAIL', 'PHONE', 'IN_PERSON', 'POSTAL', 'OTHER', 'UNKNOWN']
</script>

<template>
  <div class="row">
    <h2>{{ t('windows') }}</h2>
    <button type="button" :disabled="windows.length >= 100" @click="windows.push(emptyWindow())">
      <Plus :size="16" />{{ t('admin.addWindow') }}
    </button>
  </div>
  <p>{{ t('admin.localOnly') }}</p>
  <section v-for="(w, i) in windows" :key="i" class="batch stack">
    <div class="row">
      <strong>#{{ i + 1 }}</strong>
      <button type="button" @click="windows.splice(i, 1)">{{ t('admin.remove') }}</button>
    </div>
    <div class="fields">
      <label>{{ t('admin.slot') }}<input v-model.trim="w.slotKey" pattern="[A-Za-z0-9_.\-]{1,64}" maxlength="64" required></label>
      <label>{{ t('admin.label') }}<input v-model.trim="w.label" required maxlength="128"></label>
      <label>{{ t('admin.opening') }}
        <select v-model="w.openingMode">
          <option v-for="mode in modes" :key="mode" :value="mode">{{ mode === 'FIXED_DATE' ? t('admin.fixed') : t('opening.' + mode) }}</option>
        </select>
      </label>
      <template v-if="w.openingMode === 'FIXED_DATE'">
        <label>{{ t('registrationDate') }}<LocalField v-model="w.startDate" required min="1000-01-01" /></label>
        <label>{{ t('admin.time') }}<LocalField time v-model="w.startTime" /></label>
      </template>
      <label>{{ t('admin.registrationZone') }}<input v-model.trim="w.timezone" list="zones" :placeholder="t('zoneUnknown')"></label>
      <label>{{ t('admin.method') }}
        <select v-model="w.method">
          <option v-for="method in methods" :key="method" :value="method">{{ t('method.' + method) }}</option>
        </select>
      </label>
      <label>{{ t('admin.address') }}
        <input v-model.trim="w.address" :type="w.method === 'ONLINE' ? 'url' : w.method === 'EMAIL' ? 'email' : 'text'"
          maxlength="1024" :placeholder="t('addressUnknown')">
      </label>
    </div>
    <label v-if="!fromBatch"><input type="checkbox" v-model="w.inheritable">{{ t('admin.inherit') }}</label>
  </section>
</template>
