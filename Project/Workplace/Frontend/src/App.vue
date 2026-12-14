<script setup lang="ts">
import { computed, onUnmounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ArrowUpDown, ChevronDown, ExternalLink, Info, RefreshCw, SlidersHorizontal, X } from '@lucide/vue'
import Toolbar from './shared/Toolbar.vue'
import BannerArt from './shared/BannerArt.vue'
import CalendarArt from './shared/CalendarArt.vue'
import { displayDate } from './shared/dates'
import type { Locale } from './shared/preferences'
import FilterPanel from './public/FilterPanel.vue'
import { useSchedule } from './public/schedule'
import { useDirectory } from './public/filters/directory'
import { dimensions, emptyFilters, filterParams, scopes, sizes, sorts } from './public/filters/query'

const { t, locale } = useI18n()
const drawer = ref<HTMLDialogElement>()
const editing = ref(false)
const { options, failed, retry: retryDirectory } = useDirectory()
const { query, update, countsFor, filtered, result, state, retry } = useSchedule(() => drawer.value?.close())
const sort = computed({
  get: () => query.value.sort,
  set: sort => update({ sort }),
})
const size = computed({
  get: () => query.value.size,
  set: size => update({ size }),
})
const media = window.matchMedia('(max-width: 980px)')
const compact = ref(media.matches)
function resize() {
  drawer.value?.close()
  compact.value = media.matches
}
media.addEventListener('change', resize)
onUnmounted(() => media.removeEventListener('change', resize))
const draft = ref(emptyFilters())
const draftChanged = computed(() => filterParams(draft.value).toString() !== filterParams(query.value.filters).toString())
const narrowed = computed(() => filtered.value || query.value.scope !== 'CURRENT')
const selections = computed(() => dimensions.flatMap(key => query.value.filters[key].map(id => ({
  key, id, name: options.value[key].find(o => o.id === id)?.name ?? '#' + id,
}))))
function remove(key: typeof dimensions[number], id: string) {
  const filters = query.value.filters
  update({ filters: { ...filters, [key]: filters[key].filter(value => value !== id) } })
}
function openFilters() {
  draft.value = { ...query.value.filters }
  editing.value = true
  drawer.value?.showModal()
}
function reset() {
  update({ filters: emptyFilters(), scope: 'CURRENT' })
}
function date(value: string) {
  return displayDate(value, locale.value as Locale)
}
function place(key: 'countryIds' | 'cityIds', id: number, fallback: string) {
  const item = options.value[key].find(o => o.id === String(id))
  return item ? [item.name, item.local].filter(Boolean).join(' · ') : fallback
}
</script>

<template>
  <Toolbar />
  <main class="wrap">
    <div class="hero">
      <div>
        <h1>{{ t('title') }}</h1>
        <p>{{ t('intro') }}</p>
      </div>
      <BannerArt />
    </div>
    <div class="workspace">
      <aside v-if="!compact">
        <FilterPanel :filters="query.filters" :options="options" :facets="countsFor(query.filters)"
          :pending="state === 'loading'" @edit="update({ filters: $event })" :failed="failed" @retry="retryDirectory" />
      </aside>
      <dialog v-else ref="drawer" class="drawer" @close="editing = false" :aria-label="t('filters')">
        <FilterPanel v-if="editing" :filters="draft" :options="options" :facets="countsFor(draft)"
          :pending="state === 'loading'" :changed="draftChanged" @edit="draft = $event" :failed="failed" drawer @retry="retryDirectory"
          @close="drawer?.close()" @apply="update({ filters: draft }); drawer?.close()" />
      </dialog>
      <section class="results" :aria-label="t('title')">
        <div class="result-bar">
          <div class="scopes">
            <button v-for="key in scopes" :key="key" :aria-pressed="query.scope === key" @click="update({ scope: key })">
              {{ t('scope.' + key) }}
              <span v-if="query.scope === key && result" class="count">{{ result.total }}</span>
            </button>
          </div>
          <button class="show-filters" @click="openFilters">
            <SlidersHorizontal :size="17" /> {{ t('filters') }}<b v-if="filtered">•</b>
          </button>
          <label class="picker sort">
            <ArrowUpDown :size="16" />{{ t('sort.' + sort) }}<ChevronDown :size="15" />
            <select v-model="sort" :aria-label="t('sortLabel')">
              <option v-for="key in sorts" :key="key" :value="key">{{ t('sort.' + key) }}</option>
            </select>
          </label>
        </div>

        <div v-if="selections.length" class="selections">
          <button v-for="{ key, id, name } in selections" :key="key + id" :aria-label="t('remove', { name })"
            @click="remove(key, id)">{{ name }}<X :size="14" /></button>
        </div>
        <div v-if="!result?.items.length" role="status" class="message">
          <CalendarArt />
          <h2 v-if="state === 'loading'">{{ t('loading') }}</h2>
          <h2 v-else-if="state === 'invalid'">{{ t('reversed') }}</h2>
          <template v-else-if="result && query.page > 1">
            <h2>{{ t('pageEmpty') }}</h2>
            <button class="primary" @click="update({ page: 1 })">{{ t('firstPage') }}</button>
          </template>
          <template v-else-if="state === 'failed'">
            <h2>{{ t('error') }}</h2>
            <p>{{ t('errorHint') }}</p>
            <button class="primary" @click="retry(); if (failed) retryDirectory()"><RefreshCw :size="16" />{{ t('retry') }}</button>
          </template>
          <template v-else>
            <h2>{{ t(narrowed ? 'noMatch' : 'empty') }}</h2>
            <p>{{ t(narrowed ? 'change' : 'emptyHint') }}</p>
            <button v-if="narrowed" class="primary" @click="reset">{{ t('reset') }}</button>
          </template>
        </div>
        <template v-else>
          <article v-for="{ exam, sources, freshness } in result.items" :key="exam.id">
            <strong>{{ exam.status === 'POSTPONED' ? t('unknown') : date(exam.examDateStart) }}
              <template v-if="exam.examDateEnd && exam.status !== 'POSTPONED'">– {{ date(exam.examDateEnd) }}</template>
            </strong>
            <h2>{{ exam.examName }} {{ exam.level }}</h2>
            <p>{{ [place('countryIds', exam.countryId, exam.country),
              exam.cityId ? place('cityIds', exam.cityId, exam.city ?? '') : t('cityUnknown'), exam.center].filter(Boolean).join(' · ') }}</p>
            <p>{{ t('status.' + exam.status) }} · {{ t('registrationDate') }} · {{ exam.earliest ? date(exam.earliest) : t('unknown') }}</p>
            <p v-if="freshness === 'STALE'">{{ t('stale') }}</p>
            <template v-for="source in sources" :key="source.url">
              <a v-if="/^https?:\/\//i.test(source.url)" :href="source.url" target="_blank" rel="noopener noreferrer">
                {{ t('source') }} <ExternalLink :size="15" />
              </a>
            </template>
          </article>
        </template>
        <div v-if="result && (query.page > 1 || result.total > 0)" class="row pages">
          <label>{{ t('pageSize') }}
            <select v-model="size" :aria-label="t('pageSize')">
              <option v-for="n in sizes" :key="n" :value="n">{{ n }}</option>
            </select>
          </label>
          <button :disabled="query.page === 1" @click="update({ page: query.page - 1 })">{{ t('previous') }}</button>
          {{ query.page }}
          <button :disabled="query.page * query.size >= result.total" @click="update({ page: query.page + 1 })">{{ t('next') }}</button>
        </div>
      </section>
    </div>
  </main>
  <footer class="wrap"><Info :size="16" />{{ t('notice') }}</footer>
</template>
