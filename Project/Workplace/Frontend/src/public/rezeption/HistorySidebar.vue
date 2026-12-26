<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { MessageSquareText, Search, Trash2, X } from '@lucide/vue'
import { groupHistory, type HistoryEntry, type HistoryGroup } from './model'

const props = defineProps<{
  entries: HistoryEntry[]
  currentId: string | null
}>()
const emit = defineEmits<{
  (event: 'select', id: string): void
  (event: 'remove', id: string): void
  (event: 'clear-all'): void
  (event: 'close'): void
}>()

const { t, locale } = useI18n()
const query = ref('')
const confirmingId = ref<string | null>(null)
const clearArmed = ref(false)

const groups = computed<HistoryGroup[]>(() => groupHistory(props.entries, query.value, Date.now()))
const searching = computed(() => query.value.trim().length > 0)

// 列表变化或搜索词改变时收起旧的删除确认，避免误删新条目。
watch([() => props.entries, query], () => {
  confirmingId.value = null
  clearArmed.value = false
})

function displayTime(updatedAt: number, group: HistoryGroup['key']): string {
  const date = new Date(updatedAt)
  if (!Number.isFinite(date.valueOf())) return ''
  if (group !== 'earlier') {
    return new Intl.DateTimeFormat(locale.value === 'en' ? 'en-GB' : 'zh-CN', {
      hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
    }).format(date)
  }
  return locale.value === 'en'
    ? new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short' }).format(date)
    : `${date.getMonth() + 1}月${date.getDate()}日`
}

function titleOf(entry: HistoryEntry) {
  return entry.title.trim() || t('rezeption.history.untitled')
}

function choose(id: string) {
  confirmingId.value = null
  emit('select', id)
}

function remove(entry: HistoryEntry) {
  if (confirmingId.value !== entry.id) {
    confirmingId.value = entry.id
    clearArmed.value = false
    return
  }
  confirmingId.value = null
  emit('remove', entry.id)
}

function clearAll() {
  if (!clearArmed.value) {
    clearArmed.value = true
    confirmingId.value = null
    return
  }
  clearArmed.value = false
  emit('clear-all')
}
</script>

<template>
  <aside id="rezeption-history" class="history-panel" :aria-label="t('rezeption.history.title')" @keydown.esc="emit('close')">
    <header class="history-head">
      <h2>{{ t('rezeption.history.title') }}</h2>
      <span class="history-count">{{ t('rezeption.history.count', { count: entries.length }) }}</span>
      <button type="button" class="icon-button" :aria-label="t('rezeption.history.hide')" :title="t('rezeption.history.hide')" @click="emit('close')">
        <X :size="18" />
      </button>
    </header>

    <label class="history-search">
      <Search :size="16" aria-hidden="true" />
      <input v-model="query" type="search" :aria-label="t('rezeption.history.search')"
        :placeholder="t('rezeption.history.searchPlaceholder')" autocomplete="off" spellcheck="false">
      <button v-if="query" type="button" class="search-clear" :aria-label="t('rezeption.history.clearSearch')" @click="query = ''">
        <X :size="15" />
      </button>
    </label>

    <div class="history-list">
      <template v-if="!entries.length">
        <div class="history-empty">
          <MessageSquareText :size="30" aria-hidden="true" />
          <p class="empty-title">{{ t('rezeption.history.empty') }}</p>
          <p class="empty-hint">{{ t('rezeption.history.emptyHint') }}</p>
        </div>
      </template>
      <template v-else-if="!groups.length">
        <div class="history-empty">
          <Search :size="28" aria-hidden="true" />
          <p class="empty-title">{{ t('rezeption.history.noMatch') }}</p>
          <p class="empty-hint">{{ t('rezeption.history.noMatchHint') }}</p>
        </div>
      </template>
      <section v-for="group in groups" :key="group.key" class="history-group">
        <h3>{{ t('rezeption.history.' + group.key) }}</h3>
        <ul>
          <li v-for="entry in group.items" :key="entry.id" class="history-item"
            :class="{ current: entry.id === currentId, confirming: confirmingId === entry.id }">
            <button type="button" class="entry-open"
              :aria-label="t('rezeption.history.openConversation', { title: titleOf(entry) })"
              :aria-current="entry.id === currentId ? 'true' : undefined"
              :title="titleOf(entry)" @click="choose(entry.id)">
              <span class="entry-title">{{ titleOf(entry) }}</span>
              <span class="entry-meta">
                <span>{{ displayTime(entry.updatedAt, group.key) }}</span>
                <span v-if="entry.id === currentId" class="current-badge">{{ t('rezeption.history.current') }}</span>
              </span>
            </button>
            <div class="entry-actions">
              <template v-if="confirmingId === entry.id">
                <button type="button" class="danger" @click="remove(entry)">
                  {{ t('rezeption.history.removeConfirm') }}
                </button>
                <button type="button" class="cancel" @click="confirmingId = null">
                  {{ t('rezeption.history.cancel') }}
                </button>
              </template>
              <button v-else type="button" class="entry-remove"
                :aria-label="t('rezeption.history.remove', { title: titleOf(entry) })"
                :title="t('rezeption.history.remove', { title: titleOf(entry) })" @click="remove(entry)">
                <Trash2 :size="15" />
              </button>
            </div>
          </li>
        </ul>
      </section>
    </div>

    <footer v-if="entries.length" class="history-foot">
      <template v-if="clearArmed">
        <button type="button" class="danger" @click="clearAll">{{ t('rezeption.history.clearAllConfirm') }}</button>
        <button type="button" class="cancel" @click="clearArmed = false">{{ t('rezeption.history.cancel') }}</button>
      </template>
      <button v-else type="button" class="clear-all" @click="clearAll">
        <Trash2 :size="14" aria-hidden="true" />{{ t('rezeption.history.clearAll') }}
      </button>
    </footer>
  </aside>
</template>

<style scoped>
.history-panel {
  width: 280px; flex: none; display: flex; flex-direction: column; min-height: 0;
  border-right: 1px solid var(--edge); background: var(--field);
}
.history-head { display: flex; align-items: center; gap: 8px; padding: 18px 14px 12px 16px; border-bottom: 1px solid var(--line); }
.history-head h2 { font-size: 16px; margin: 0; white-space: nowrap; }
.history-count { font-size: 12px; color: var(--muted); margin-right: auto; }
.icon-button { display: inline-flex; align-items: center; justify-content: center; width: 34px; height: 34px; border-radius: 8px; color: var(--muted); flex: none; }
.icon-button:hover { color: var(--ink); background: color-mix(in srgb, var(--ink) 6%, transparent); border: 0; }
.history-search { display: flex; align-items: center; gap: 7px; margin: 12px 14px 8px; padding: 0 9px; min-height: 38px;
  border: 1px solid var(--edge); border-radius: 10px; background: var(--paper); color: var(--muted); }
.history-search:focus-within { border-color: var(--blue); box-shadow: 0 0 0 2px color-mix(in srgb, var(--blue) 14%, transparent); }
.history-search input { flex: 1; min-width: 0; border: 0; outline: 0; background: transparent; color: var(--ink); font: inherit; font-size: 14px; padding: 8px 0; }
.history-search input::placeholder { color: var(--muted); }
.search-clear { display: inline-flex; align-items: center; justify-content: center; width: 26px; height: 26px; border-radius: 6px; color: var(--muted); flex: none; }
.search-clear:hover { color: var(--ink); border: 0; }
.history-list { flex: 1; min-height: 0; overflow-y: auto; padding: 6px 10px 14px; overscroll-behavior: contain; scrollbar-width: thin; scrollbar-color: var(--edge) transparent; }
.history-group + .history-group { margin-top: 10px; }
.history-group h3 { font-size: 12px; font-weight: 600; color: var(--muted); letter-spacing: .04em; margin: 10px 6px 6px; }
.history-group ul { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 4px; }
.history-item { display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: center; border: 1px solid transparent; border-radius: 8px; }
.history-item:hover { background: color-mix(in srgb, var(--ink) 5%, transparent); }
.history-item.current { border-color: color-mix(in srgb, var(--blue) 45%, transparent); background: color-mix(in srgb, var(--blue) 8%, transparent); }
.history-item.confirming { background: color-mix(in srgb, var(--warning) 7%, transparent); border-color: color-mix(in srgb, var(--warning) 40%, transparent); }
.entry-open { display: flex; flex-direction: column; align-items: flex-start; gap: 3px; min-width: 0; width: 100%; text-align: left; padding: 8px 6px 8px 9px; border-radius: 8px; }
.entry-title { width: 100%; font-size: 14px; color: var(--ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.entry-meta { display: flex; align-items: center; gap: 7px; font-size: 11px; color: var(--muted); }
.current-badge { color: var(--blue); font-weight: 600; }
.entry-actions { display: flex; align-items: center; gap: 4px; padding-right: 5px; }
.entry-actions button { font-size: 12px; min-height: 30px; padding: 4px 7px; border-radius: 6px; white-space: nowrap; }
.entry-remove { display: inline-flex; align-items: center; justify-content: center; width: 30px; height: 30px; padding: 0; color: var(--muted); border-radius: 6px; }
.entry-remove:hover { color: var(--warning); border: 0; background: color-mix(in srgb, var(--warning) 10%, transparent); }
.danger { color: var(--paper); background: var(--warning); border: 0; font-weight: 600; }
.danger:enabled:hover { color: var(--paper); background: color-mix(in srgb, var(--warning) 82%, #000); border: 0; }
.cancel { color: var(--ink); border: 1px solid var(--edge); background: var(--paper); }
.cancel:hover { border-color: var(--blue); }
.history-empty { display: flex; flex-direction: column; align-items: center; text-align: center; gap: 4px; padding: 36px 16px; color: var(--muted); }
.history-empty svg { color: var(--muted); margin-bottom: 6px; }
.empty-title { font-size: 14px; color: var(--ink); font-weight: 600; margin: 0; }
.empty-hint { font-size: 12px; margin: 0; max-width: 200px; }
.history-foot { border-top: 1px solid var(--line); padding: 10px 14px; display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.history-foot button { font-size: 12px; min-height: 32px; padding: 5px 9px; border-radius: 7px; display: inline-flex; align-items: center; gap: 5px; }
.clear-all { color: var(--muted); }
.clear-all:hover { color: var(--warning); }
@media (max-width: 1023px) {
  .history-panel { position: fixed; top: 0; bottom: 0; left: 0; z-index: 30; width: min(320px, 88vw); box-shadow: 0 14px 40px #10131b40; }
  .history-head { padding-top: 16px; }
}
</style>
