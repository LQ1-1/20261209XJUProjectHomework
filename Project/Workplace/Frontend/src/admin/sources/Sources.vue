<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ArrowLeft, Plus, RefreshCw, Settings } from '@lucide/vue'
import { adminTime } from '../../shared/dates'
import { api, HttpError } from '../access/session'
import { useRead, useAction } from '../requests'
import { useDisplayZone } from '../time'
import Feedback from '../Feedback.vue'
import Maintenance from './Maintenance.vue'
import './sources.css'

interface Item {
  sourceId: number
  url: string
  name: string | null
  planId: number | null
  state: 'WAITING' | 'DRAFT' | 'ACTIVE' | 'PAUSED'
  updatedAt: string
}
const { t } = useI18n()
const { zone } = useDisplayZone()
const url = ref('')
const maintenance = ref(false)
const selected = ref<Item>()
const receipt = ref<{ sourceId: number; duplicate: boolean }>()
const { data, pending, error, reload } = useRead<Item[]>(() => maintenance.value ? undefined : 'sources/links')
const save = useAction()
const items = computed(() => {
  const id = receipt.value?.sourceId
  return id ? data.value?.slice().sort((a,b) => Number(b.sourceId === id) - Number(a.sourceId === id)) : data.value
})
function linkTitle(address: string) {
  const code = address.match(/\/ins\/([a-z]{2})\//i)?.[1]?.toUpperCase()
  return code ? 'Goethe · ' + code : t('admin.scheduleLink')
}
const rematching = ref(false)
function submit(waiting?: Item) {
  rematching.value = !!waiting
  receipt.value = undefined
  save.run(async () => {
    try {
      receipt.value = await api('sources/links', 'POST', { url: waiting?.url ?? url.value.trim() })
      if (!waiting) url.value = ''
      reload()
    } catch (e) {
      if (!(e instanceof HttpError)) throw e
      if (e.status === 409) save.error.value = 'regionExcluded'
      else if (e.status === 422) save.error.value = 'goetheOnly'
      else if (e.status === 400) save.error.value = 'sourceUrl'
      else throw e
    }
  })
}
function manage(item?: Item) {
  selected.value = item
  maintenance.value = true
  receipt.value = undefined
}
</script>

<template>
  <section v-if="maintenance" class="sources">
    <button class="return" @click="maintenance = false"><ArrowLeft :size="16" />{{ t('admin.sources') }}</button>
    <Maintenance @linked="maintenance = false" :initial-plan="selected?.planId" :initial-url="selected?.url" />
  </section>
  <section v-else class="sources">
    <div class="section-head">
      <h2>{{ t('admin.sources') }}</h2>
      <button @click="reload"><RefreshCw :size="16" />{{ t('admin.refresh') }}</button>
    </div>
    <form class="intake" @submit.prevent="submit()">
      <label for="schedule-url">{{ t('admin.scheduleLink') }}</label>
      <div>
        <input id="schedule-url" v-model="url" required type="url" maxlength="1024" :disabled="save.busy.value"
          placeholder="https://www.goethe.de/…" aria-describedby="scope-note" @input="save.error.value = ''; receipt = undefined">
        <button class="primary" :disabled="save.busy.value"><Plus :size="17" />{{ t('admin.addSource') }}</button>
      </div>
      <p id="scope-note">{{ t('admin.linkHint') }}</p>
      <Feedback :error="save.error.value" :pending="save.busy.value" />
      <p v-if="receipt && rematching && !pending && !error" role="status">
        {{ t(items?.some(i => i.sourceId === receipt?.sourceId && i.planId) ? 'src.matched' : 'src.unmatched') }}
      </p>
      <p v-else-if="receipt && !rematching" role="status">{{ t(receipt.duplicate ? 'admin.linkDuplicate' : 'admin.linkSaved') }}</p>
    </form>
    <div class="section-head">
      <h3>{{ t('admin.sourceList') }} <span class="count" v-if="data">{{ data.length }}</span></h3>
      <button :disabled="save.busy.value" @click="manage()"><Settings :size="16" />{{ t('admin.maintenance') }}</button>
    </div>
    <Feedback :pending="pending" :error="error" :retry="reload" />
    <p v-if="data && !data.length" class="blank">{{ t('admin.emptyLinks') }}</p>
    <article v-for="item in items" :key="item.sourceId + '-' + item.planId" class="record link-row"
      :class="{ highlighted: receipt?.sourceId === item.sourceId }">
      <div>
        <strong>{{ item.name || linkTitle(item.url) }} · #{{ item.sourceId }}</strong>
        <p>{{ item.url }}</p>
        <p>{{ adminTime(item.updatedAt, zone) }} · {{ zone }}</p>
      </div>
      <div class="actions">
        <strong>{{ t('admin.linkState.' + item.state) }}</strong>
        <button v-if="item.state === 'WAITING' && !item.planId" :disabled="save.busy.value || pending"
          @click="submit(item)"><RefreshCw :size="16" />{{ t('src.rematch') }}</button>
        <button :disabled="save.busy.value" @click="manage(item)">{{ t('admin.manage') }}</button>
      </div>
    </article>
  </section>
</template>
