<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import type { Detail } from '../exams/model'
import { display, type Catalog, type Center, type Place } from '../catalog/model'
import { useRead } from '../requests'

const props = defineProps<{ detail: Detail }>()
const { t, locale } = useI18n()
const catalog = useRead<Catalog>(() => 'catalog/supported')
const countries = useRead<Place[]>(() => 'geography/countries')
const cities = useRead<Place[]>(() => props.detail.data.cityId ? 'geography/cities?countryId=' + props.detail.data.countryId : undefined)
const centers = useRead<Center[]>(() => props.detail.data.centerId ? 'geography/centers?cityId=' + props.detail.data.cityId : undefined)
function place(rows: Place[] | undefined, id: number | null) {
  const match = rows?.find(row => row.id === id)
  return match ? display(match, locale.value) : '#' + id
}
</script>

<template>
  <section class="panel">
    <h3>{{ t('ops.current') }} #{{ detail.id }} · v{{ detail.data.version }}</h3>
    <strong>{{ catalog.data.value?.types.find(row => row.id === detail.data.typeId)?.name || '#' + detail.data.typeId }}
      <template v-if="detail.data.levelId">{{ catalog.data.value?.levels.find(row => row.id === detail.data.levelId)?.name || '#' + detail.data.levelId }}</template>
    </strong>
    <p>{{ place(countries.data.value, detail.data.countryId) }} ·
      {{ detail.data.cityId ? place(cities.data.value, detail.data.cityId) : t('admin.national') }}
      <template v-if="detail.data.centerId"> · {{ centers.data.value?.find(c => c.id === detail.data.centerId)?.name || '#' + detail.data.centerId }}</template>
    </p>
    <p>{{ [detail.data.examDateStart, detail.data.examDateEnd, detail.data.timezone, t('status.' + detail.data.status),
      t(detail.data.published ? 'admin.published' : 'admin.hidden')].filter(Boolean).join(' · ') }}</p>
    <p v-for="url in detail.data.sourceUrls" :key="url">{{ url }}</p>
    <p v-for="w in detail.data.windows" :key="w.slotKey">{{ [w.slotKey, w.label, w.startDate || t('opening.' + w.openingMode),
      w.startTime?.slice(0,5), w.timezone, t('method.' + w.method), w.address || t('addressUnknown')].filter(Boolean).join(' · ') }}</p>
  </section>
</template>
