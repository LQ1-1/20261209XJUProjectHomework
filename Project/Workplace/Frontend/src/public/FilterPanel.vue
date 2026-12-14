<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { RotateCcw, SlidersHorizontal, X } from '@lucide/vue'
import DateRange from '../shared/DateRange.vue'
import FacetSelect from './filters/FacetSelect.vue'
import type { Directory } from './filters/directory'
import { dimensions, emptyFilters, invalidRange, type Facets, type Filters } from './filters/query'

const { t } = useI18n()
const props = defineProps<{
  filters: Filters
  options: Directory
  facets: Partial<Facets>
  drawer?: boolean
  changed?: boolean
  failed: boolean
  pending: boolean
}>()
const emit = defineEmits<{
  close: []; apply: []; retry: []; edit: [filters: Filters]
}>()
function edit(change: Partial<Filters>) {
  emit('edit', { ...props.filters, ...change })
}
</script>

<template>
  <div class="filter-panel">
    <div class="row filter-heading">
      <h2><SlidersHorizontal :size="19" /> {{ t('filters') }}</h2>
      <button class="reset" @click="emit('edit', emptyFilters())"><RotateCcw :size="15" />{{ t('reset') }}</button>
      <button v-if="drawer" :aria-label="t('close')" @click="emit('close')"><X /></button>
    </div>
    <p v-if="failed" class="warning" role="alert">
      {{ t('directoryError') }} <button @click="emit('retry')">{{ t('retry') }}</button>
    </p>
    <div class="facet-grid">
      <FacetSelect v-for="key in dimensions" :key="key" :label="t(key)" :options="options[key]"
        :counts="facets[key]" :pending="pending && !facets[key]" :selected="filters[key]"
        @change="edit({ [key]: $event })" />
    </div>
    <DateRange :from="filters.examFrom" :to="filters.examTo" :label="t('examDate')"
      @update:from="edit({ examFrom: $event })" @update:to="edit({ examTo: $event })" />
    <DateRange :from="filters.registrationFrom" :to="filters.registrationTo" :label="t('registrationDate')"
      @update:from="edit({ registrationFrom: $event })" @update:to="edit({ registrationTo: $event })" />
    <p v-if="changed" class="draft-note">{{ t('pendingCounts') }}</p>
    <button v-if="drawer" class="primary" :disabled="invalidRange(filters)" @click="emit('apply')">
      {{ t('apply') }}
    </button>
  </div>
</template>
