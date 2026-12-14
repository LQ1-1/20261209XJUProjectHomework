import { computed, onUnmounted, ref, watch } from 'vue'
import { load, save } from '../shared/preferences'
import { filterParams, invalidRange, matchingFacets, parseQuery, queryString, type Facets, type Filters, type Query } from './filters/query'

interface Exam {
  id: number; examName: string; level: string | null; country: string; countryId: number
  cityId: number | null; city: string | null; center: string | null
  examDateStart: string; examDateEnd: string | null
  earliest: string | null; status: 'SCHEDULED' | 'RESCHEDULED' | 'CANCELLED' | 'POSTPONED'
}
interface Schedule {
  total: number; size: number; page: number; facets: Facets
  items: { exam: Exam; freshness: string; sources: { url: string }[] }[]
}

export async function read<T>(path: string, signal: AbortSignal): Promise<T> {
  const response = await fetch('/api/v1/public/' + path, {
    signal: AbortSignal.any([signal, AbortSignal.timeout(15000)]), credentials: 'omit',
  })
  if (!response.ok) throw new Error('Request failed')
  return response.json()
}

export function useSchedule(onNavigate: () => void) {
  const fromUrl = () => parseQuery(location.search, load('size'))
  const query = ref(fromUrl())
  const result = ref<Schedule>()
  const lastCounts = ref<{ applied: Query; facets: Facets }>()
  function countsFor(filters: Filters) {
    const last = lastCounts.value
    return last && last.applied.scope === query.value.scope
      ? matchingFacets(last.applied.filters, filters, last.facets) : {}
  }
  const state = ref<'loading' | 'ready' | 'failed' | 'invalid'>('loading')
  const attempt = ref(0)
  const filtered = computed(() => filterParams(query.value.filters).size > 0)
  function retry() { attempt.value++ }

  // Restore history as one snapshot. Only explicit edits reset the page or push a URL.
  function restore() {
    onNavigate()
    query.value = fromUrl()
    const url = '?' + queryString(query.value) + location.hash
    if (url !== location.search + location.hash) history.replaceState(null, '', url)
  }
  restore()
  window.addEventListener('popstate', restore)
  onUnmounted(() => window.removeEventListener('popstate', restore))

  function update(changes: Partial<Query>) {
    const next = { ...query.value, page: 1, ...changes }
    if (changes.size) save('size', String(changes.size))
    if (queryString(next) === queryString(query.value)) return
    query.value = next
    if (invalidRange(next.filters)) return
    const search = '?' + queryString(next)
    if (location.search !== search) history.pushState(null, '', search + location.hash)
  }

  watch([query, attempt], ([current], previous, cleanup) => {
    result.value = undefined
    if (invalidRange(current.filters)) {
      state.value = 'invalid'
      return
    }
    state.value = 'loading'
    const controller = new AbortController()
    const timer = setTimeout(async () => {
      try {
        const data = await read<Schedule>('exams?' + queryString(current), controller.signal)
        if (controller.signal.aborted) return
        lastCounts.value = { applied: current, facets: data.facets }
        result.value = data
        state.value = 'ready'
      } catch {
        if (!controller.signal.aborted) state.value = 'failed'
      }
    }, previous.length ? 300 : 0)
    cleanup(() => {
      clearTimeout(timer)
      controller.abort()
    })
  }, { immediate: true })
  return { query, update, countsFor, filtered, result, state, retry }
}
