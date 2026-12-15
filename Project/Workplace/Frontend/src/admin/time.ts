import { computed, inject, ref, type InjectionKey, type Ref } from 'vue'

export const displayZoneKey: InjectionKey<Ref<string>> = Symbol('displayZone')

export function supportedZone(zone: string) {
  // Server and browser may ship different versions of the time zone database.
  try {
    new Intl.DateTimeFormat('en', { timeZone: zone })
    return zone
  } catch { return 'UTC' }
}

export function useDisplayZone() {
  const global = inject(displayZoneKey, ref('Asia/Shanghai'))
  const choice = ref<string>()
  const zone = computed({
    get: () => choice.value ?? global.value,
    set: value => { choice.value = value },
  })
  const options = computed(() => [...new Set([global.value, 'Asia/Shanghai', 'UTC'])])
  return { zone, options }
}
