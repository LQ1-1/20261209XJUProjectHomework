import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { read } from '../schedule'
import { statuses, type Dimension } from './query'

interface Names { zh: string | null; en: string; de: string | null; local: string | null }
interface Named { id: number; name: string }
interface Catalog {
  languages: { id: number; code: string; names: Names }[]
  brands: Named[]
  types: Named[]
  levels: Named[]
}
interface Geography {
  countries: { id: number; names: Names; code: string }[]
  cities: { id: number; names: Names; aliases: string[]; countryId: number }[]
  centers: (Named & { cityId: number })[]
}

export interface Option {
  id: string
  name: string
  terms?: string
  local?: string | null
  context?: string
}
export type Directory = Record<Dimension, Option[]>

export function useDirectory() {
  const { t, locale } = useI18n()
  const catalog = ref<Catalog>()
  const geography = ref<Geography>()
  const failed = ref(false)
  const attempt = ref(0)
  function retry() { attempt.value++ }

  watch(attempt, async (_, __, cleanup) => {
    const controller = new AbortController()
    cleanup(() => controller.abort())
    failed.value = false
    const [places, exams] = await Promise.allSettled([
      geography.value ?? read<Geography>('geography/filters', controller.signal),
      catalog.value ?? read<Catalog>('catalog', controller.signal),
    ])
    if (controller.signal.aborted) return
    if (places.status === 'fulfilled') geography.value = places.value
    if (exams.status === 'fulfilled') catalog.value = exams.value
    failed.value = places.status === 'rejected' || exams.status === 'rejected'
  }, { immediate: true })

  const options = computed<Directory>(() => {
    const lang = locale.value
    function localized(id: number, names: Names, extra: string[]): Option {
      const name = lang === 'zh-CN' ? names.zh || names.local || names.en : names.en
      return {
        id: String(id), name, local: name === names.local ? null : names.local,
        terms: [...Object.values(names), ...extra].filter(Boolean).join(' '),
      }
    }
    const named = ({ id, name }: Named): Option => ({ id: String(id), name })
    const collator = new Intl.Collator(lang)
    const byName = (a: Option, b: Option) => collator.compare(a.name, b.name)
    const countries = geography.value?.countries.map(c => localized(c.id, c.names, [c.code])) ?? []
    const regions = new Map(countries.map(c => [c.id, c.name]))
    const cities = geography.value?.cities.map(c => ({
      ...localized(c.id, c.names, c.aliases),
      context: regions.get(String(c.countryId)),
    })) ?? []
    const locations = new Map(cities.map(c => [c.id, [c.name, c.context].filter(Boolean).join(' · ')]))
    return {
      languageIds: catalog.value?.languages.map(l => localized(l.id, l.names, [l.code])).sort(byName) ?? [],
      brandIds: catalog.value?.brands.map(named) ?? [],
      typeIds: catalog.value?.types.map(named) ?? [],
      levelIds: catalog.value?.levels.map(named) ?? [],
      countryIds: countries.sort(byName),
      cityIds: cities.sort(byName),
      centerIds: geography.value?.centers.map(c => ({
        ...named(c), context: locations.get(String(c.cityId)),
      })).sort(byName) ?? [],
      statuses: statuses.map(id => ({ id, name: t('status.' + id) })),
    }
  })
  return { options, failed, retry }
}
