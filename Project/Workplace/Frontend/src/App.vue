<script setup lang="ts">
import { computed, onUnmounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ArrowUpDown, ChevronDown, Info, RefreshCw, SlidersHorizontal, X } from '@lucide/vue'
import Toolbar from './shared/Toolbar.vue'
import BannerArt from './shared/BannerArt.vue'
import CalendarArt from './shared/CalendarArt.vue'
import ExamCard from './public/exams/ExamCard.vue'
import ResultPages from './public/exams/ResultPages.vue'
import FilterPanel from './public/FilterPanel.vue'
import { useSchedule } from './public/schedule'
import { useDirectory } from './public/filters/directory'
import { dimensions, emptyFilters, filterParams, scopes, sorts } from './public/filters/query'

const { t } = useI18n()
const drawer = ref<HTMLDialogElement>()
const editing = ref(false)
const { options, failed, retry: retryDirectory } = useDirectory()
const { query, update, countsFor, filtered, result, state, retry } = useSchedule(() => drawer.value?.close())
const sort = computed({
  get: () => query.value.sort,
  set: sort => update({ sort }),
})
const results = ref<HTMLElement>()
function paginate(changes: { page: number } | { size: typeof query.value.size }) {
  update(changes)
  results.value?.focus({ preventScroll: true })
  results.value?.scrollIntoView({ block: 'start' })
}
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
      <section ref="results" class="results" tabindex="-1" :aria-busy="state === 'loading'" :aria-label="t('title')">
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
          <ExamCard v-for="card in result.items" :key="card.exam.id" :card="card" :directory="options" />
        </template>
        <ResultPages v-if="result && result.total > 0" :total="result.total" :page="query.page"
          :size="query.size" @page="paginate({ page: $event })" @size="paginate({ size: $event })" />
      </section>
    </div>
  </main>
  <footer class="wrap">
    <Info :size="16" />{{ t('notice') }}
    <a href="/admin">{{ t('admin.title') }}</a>
  </footer>
</template>
