<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { ChevronLeft, ChevronRight } from '@lucide/vue'
import { sizes, type Query } from '../filters/query'
import { pageNumbers } from './pages'

const { t } = useI18n()
const props = defineProps<{ total: number; page: number; size: Query['size'] }>()
const emit = defineEmits<{ page: [value: number]; size: [value: Query['size']] }>()
const pageSize = computed({ get: () => props.size, set: value => emit('size', value) })
const last = computed(() => Math.ceil(props.total / props.size))
</script>

<template>
  <nav class="pages" :aria-label="t('pagination')">
    <label>{{ t('pageSize') }}
      <select v-model="pageSize" :aria-label="t('pageSize')">
        <option v-for="n in sizes" :key="n" :value="n">{{ n }}</option>
      </select>
    </label>
    <div v-if="last > 1" class="page-links">
      <button :aria-label="t('previous')" :disabled="page <= 1" @click="emit('page', Math.min(page - 1, last))">
        <ChevronLeft :size="18" />
      </button>
      <template v-for="(n, index) in pageNumbers(page, last)" :key="index">
        <span v-if="n === '…'" aria-hidden="true">…</span>
        <button v-else :aria-current="page === n ? 'page' : undefined" :aria-label="t('pageNumber', { n })"
          @click="page !== n && emit('page', n)">{{ n }}</button>
      </template>
      <button :aria-label="t('next')" :disabled="page >= last" @click="emit('page', page + 1)">
        <ChevronRight :size="18" />
      </button>
    </div>
  </nav>
</template>

<style scoped>
.pages, .page-links, label { display: flex; align-items: center; flex-wrap: wrap; }
.pages { justify-content: space-between; gap: 12px; padding: 24px 0; font-size: 14px; }
label { gap: 8px; color: var(--muted); }
select { padding: 7px; background: var(--field); border: 1px solid var(--edge); color: var(--ink); }
.page-links { gap: 4px; justify-content: center; }
.page-links button { min-width: 36px; height: 38px; padding: 0 6px; font-weight: 600; }
.page-links button[aria-current] { background: var(--ink); color: var(--paper); cursor: default; }
.page-links button:not([aria-current]):enabled:hover { outline: 1px solid var(--blue); }
@media (max-width: 550px) {
  .pages { justify-content: center; }
  .page-links { width: 100%; gap: 2px; }
  .page-links button { min-width: 30px; height: 40px; padding: 0 3px; }
}
</style>
