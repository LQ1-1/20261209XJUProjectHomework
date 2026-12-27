import { ref, shallowRef, type Ref, type ShallowRef } from 'vue'
import {
  HISTORY_LIMIT, buildHistoryEntry, clearSession, cloneMessages, createConversationId, filterHistory, groupHistory,
  loadHistory, loadSessionState, recoverMessages, saveHistory, saveSession, upsertHistory,
  type HistoryEntry, type HistoryGroup, type SessionState, type StoredMessage,
} from './model.ts'

export interface ConversationHistory {
  messages: Ref<StoredMessage[]>
  currentId: Ref<string | null>
  entries: ShallowRef<HistoryEntry[]>
  groups: (query: string) => HistoryGroup[]
  search: (query: string) => HistoryEntry[]
  /** 页面状态变化后保存当前会话，并同步历史快照。 */
  sync: () => void
  /** 开始新对话（保留历史中的旧对话）。 */
  startNew: () => void
  /** 打开一条历史对话；不存在时返回 false。 */
  open: (id: string) => boolean
  /** 删除一条历史对话；删除当前对话后回到新对话状态。 */
  remove: (id: string) => void
  /** 清空历史记录；当前对话保留为未归档的新对话。 */
  clearAll: () => void
}

function defaultStorage(): Storage | undefined {
  try {
    return typeof window === 'undefined' ? undefined : window.sessionStorage
  } catch {
    return undefined
  }
}

/**
 * 当前标签页的对话历史管理。
 * - 当前会话与历史记录分开保存：切换会话、刷新或新对话均不会丢失已保存的对话；
 * - 每次有效变化写入当前会话，同时更新历史快照（首条提问作为标题，按更新时间倒序，最多 50 条）；
 * - 历史存于同一标签页的 sessionStorage，关闭标签页后不保留，不依赖后端账户；
 * - 存储不可用或内容损坏时退回内存/空列表。
 */
export function createConversationHistory(storage?: Storage, now: () => number = () => Date.now()): ConversationHistory {
  const effectiveStorage = storage ?? defaultStorage()
  const initial = loadSessionState(effectiveStorage)
  const messages = ref<StoredMessage[]>(initial.messages)
  const currentId = ref<string | null>(initial.id)
  const entries = shallowRef<HistoryEntry[]>(loadHistory(effectiveStorage))

  function snapshot() {
    try {
      return cloneMessages(messages.value)
    } catch {
      return messages.value.map(item => ({ ...item }))
    }
  }

  function hasUserMessage(list: StoredMessage[]) {
    return list.some(item => item.role === 'user' && item.text.trim())
  }

  // 清空历史后，当前对话在用户再次提问前不重新归档。
  let unarchivedUserCount: number | null = null

  function userCount(list: StoredMessage[]) {
    return list.filter(item => item.role === 'user' && item.text.trim()).length
  }

  function persistCurrent() {
    const state = snapshot()
    if (!userCount(state)) {
      clearSession(effectiveStorage)
      return
    }
    if (!currentId.value && unarchivedUserCount !== null && userCount(state) <= unarchivedUserCount) {
      saveSession(effectiveStorage, state, null)
      return
    }
    if (!currentId.value) currentId.value = createConversationId()
    const id = currentId.value
    saveSession(effectiveStorage, state, id)
    const existing = entries.value.find(item => item.id === id)
    const entry = buildHistoryEntry(id, state, now(), existing)
    if (!entry) return
    // 内容没有变化（例如刚打开一条历史对话时依赖触发的保存）不刷新更新时间，避免历史顺序跳动。
    if (existing && JSON.stringify(existing.messages) === JSON.stringify(entry.messages)) return
    entries.value = upsertHistory(entries.value, entry)
    saveHistory(effectiveStorage, entries.value)
  }

  function sync() {
    persistCurrent()
  }

  // 保存未归档对话（如清空历史后的当前对话）时保持 sessionStorage 可恢复，但不生成历史条目。
  function startNew() {
    unarchivedUserCount = null
    currentId.value = null
    messages.value = []
    clearSession(effectiveStorage)
  }

  function adoptUnarchived() {
    unarchivedUserCount = userCount(messages.value) || null
  }

  function open(id: string) {
    const entry = entries.value.find(item => item.id === id)
    if (!entry) return false
    unarchivedUserCount = null
    currentId.value = entry.id
    messages.value = recoverMessages(cloneMessages(entry.messages))
    saveSession(effectiveStorage, snapshot(), entry.id)
    return true
  }

  function remove(id: string) {
    entries.value = entries.value.filter(item => item.id !== id)
    saveHistory(effectiveStorage, entries.value)
    if (currentId.value === id) startNew()
  }

  function clearAll() {
    entries.value = []
    saveHistory(effectiveStorage, entries.value)
    if (currentId.value) {
      currentId.value = null
      unarchivedUserCount = userCount(messages.value)
      saveSession(effectiveStorage, snapshot(), null)
    } else {
      unarchivedUserCount = userCount(messages.value) || null
    }
  }

  // 旧版会话（version 1 且没有对话编号）：把当前有效对话纳入历史。
  if (initial.legacy && hasUserMessage(messages.value)) persistCurrent()
  // 已有对话编号但历史记录丢失（例如历史存储被清掉）：重新归档当前对话。
  else if (initial.id && hasUserMessage(messages.value)
    && !entries.value.some(item => item.id === initial.id)) persistCurrent()
  // 清空历史后刷新页面：当前对话没有历史编号，保持不归档直到用户再次提问。
  else if (!initial.legacy && !initial.id && hasUserMessage(messages.value)) adoptUnarchived()

  return {
    messages,
    currentId,
    entries,
    groups: (query: string) => groupHistory(entries.value, query, now()),
    search: (query: string) => filterHistory(entries.value, query),
    sync,
    startNew,
    open,
    remove,
    clearAll,
  }
}

export type { HistoryEntry, HistoryGroup, SessionState, StoredMessage }
export { HISTORY_LIMIT }
