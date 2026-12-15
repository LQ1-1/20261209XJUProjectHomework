import { ref, shallowRef, watch } from 'vue'
import { api, HttpError } from './access/session'

export function message(e: unknown) {
  if (e instanceof HttpError) {
    switch (e.status) {
      case 400: return 'invalid'
      case 401: return 'loginFailed'
      case 403: return 'denied'
      case 404: return 'missing'
      case 409: return 'conflict'
      case 413: return 'sampleSize'
      case 429: return 'cooling'
      case 503: return 'notReady'
    }
  }
  return 'failed'
}

export function useAction() {
  const busy = ref(false)
  const error = ref('')
  async function run(action: () => Promise<void>) {
    if (busy.value) return
    busy.value = true
    error.value = ''
    try { await action() }
    catch (e) { error.value = message(e) }
    finally { busy.value = false }
  }
  return { busy, error, run }
}

// Scope responses to the selected parent or page, including when an editor closes.
export function useRead<T>(path: () => string | undefined) {
  const data = shallowRef<T>()
  const error = ref('')
  const pending = ref(false)
  const revision = ref(0)
  function reload() { revision.value++ }
  watch([path, revision], async ([url], _, cleanup) => {
    let stale = false
    cleanup(() => { stale = true })
    error.value = ''
    data.value = undefined
    pending.value = !!url
    if (!url) return
    try {
      const result = await api<T>(url)
      if (!stale) data.value = result
    } catch (e) {
      if (!stale) error.value = message(e)
    } finally {
      if (!stale) pending.value = false
    }
  }, { immediate: true })
  return { data, pending, error, reload }
}
