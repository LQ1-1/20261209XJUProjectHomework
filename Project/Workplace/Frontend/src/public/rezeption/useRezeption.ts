import { computed, onUnmounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchExamsPage, postTurn, TurnError } from './api'
import { createConversationHistory } from './history.ts'
import {
  FIRST_VISIBLE, classifyFailure, dedupeCards, initialCards,
  type RezeptionRequest, type StoredMessage, type TurnContext, type TurnQuery, type TurnResponse,
} from './model.ts'

function browserTimeZone() {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Shanghai'
  } catch {
    return 'Asia/Shanghai'
  }
}

function sessionStore(): Storage | undefined {
  try {
    return typeof window === 'undefined' ? undefined : window.sessionStorage
  } catch {
    return undefined
  }
}

/**
 * F04 AI Rezeption 会话状态机。
 * - 每个标签页一次只提交一轮；取消、新对话或切换会话后丢弃旧响应；
 * - 当前会话写入 sessionStorage，刷新可恢复；对话历史由 useConversationHistory 管理；
 * - 失败时保留提问与上下文，支持重试与筛选跳转。
 */
export function useRezeption() {
  const { locale } = useI18n()
  const storage = sessionStore()
  const history = createConversationHistory(storage)
  const { messages, entries, currentId } = history
  const pending = ref(false)
  const cancelling = ref(false)
  let controller: AbortController | undefined
  let epoch = 0
  let activeTarget: StoredMessage | undefined
  let activeText = ''

  /** 最近一次可用的上下文：优先最后一条成功回复，其次失败轮次携带的上下文。 */
  const context = computed<TurnContext | null>(() => {
    for (let i = messages.value.length - 1; i >= 0; i--) {
      const item = messages.value[i]
      if (!item) continue
      if (item.role === 'assistant' && item.response) return item.response.context ?? null
      if (item.role === 'user') return item.context ?? null
    }
    return null
  })

  // 消息、卡片缓存、加载更多与失败标记的任何有效变化都写入当前会话与历史快照。
  watch(messages, () => history.sync(), { deep: true })

  onUnmounted(() => {
    epoch++
    controller?.abort()
  })

  async function runTurn(text: string, userContext: TurnContext | null, target: StoredMessage) {
    const currentEpoch = ++epoch
    controller?.abort()
    controller = new AbortController()
    const signal = controller.signal
    activeTarget = target
    activeText = text
    pending.value = true
    cancelling.value = false
    const uiLocale = (locale.value === 'en' ? 'en' : 'zh-CN')
    const payload: RezeptionRequest = {
      message: text, uiLocale, timeZone: browserTimeZone(), context: userContext,
    }
    // Only send the immediately preceding casual exchange, never search results or later retries.
    const index = messages.value.indexOf(target)
    const prior = messages.value[index - 2]?.response
    const question = messages.value[index - 3]
    if (prior?.kind === 'CHAT' && question?.role === 'user') {
      payload.previousChat = { question: question.text, answer: prior.message }
    }
    try {
      const response = await postTurn(payload, signal)
      if (currentEpoch !== epoch || signal.aborted) return
      applyResponse(target, response)
    } catch (error) {
      if (currentEpoch !== epoch || signal.aborted) return
      if (error instanceof DOMException && error.name === 'TimeoutError') {
        target.failed = { kind: 'timeout', status: 0, code: 'AI_TIMEOUT', retryText: text }
      } else if (error instanceof DOMException && error.name === 'AbortError') {
        target.failed = { kind: 'cancelled', status: 0, code: 'CANCELLED', retryText: text }
      } else if (error instanceof TurnError) {
        target.failed = { ...classifyFailure(error.status, error.code, error.requestId), retryText: text }
      } else {
        target.failed = { ...classifyFailure(0, 'NETWORK_ERROR'), retryText: text }
      }
    } finally {
      if (currentEpoch === epoch) {
        pending.value = false
        cancelling.value = false
        activeTarget = undefined
      }
    }
  }

  function applyResponse(target: StoredMessage, response: TurnResponse) {
    target.failed = undefined
    target.response = response
    target.text = response.message
    if (response.kind === 'EXAMS') {
      const { visible, rest } = initialCards(response)
      target.cards = dedupeCards(visible, rest)
      target.shown = visible.length
      target.nextPage = 2
    } else {
      target.cards = undefined
      target.shown = undefined
      target.nextPage = undefined
    }
    target.loadingMore = false
    target.moreError = ''
  }

  /** 发送一条新消息：追加用户消息与助手占位，成功后就地填充。 */
  async function send(rawText: string) {
    const text = rawText.trim()
    if (!text || pending.value) return
    const userContext = context.value
    messages.value.push({ role: 'user', text, context: userContext })
    messages.value.push({ role: 'assistant', text: '' })
    const target = messages.value[messages.value.length - 1]!
    await runTurn(text, userContext, target)
  }

  /** 重试失败的一轮：保留原提问，只替换失败占位，历史中不重复显示用户消息。 */
  async function retry(index: number) {
    const failed = messages.value[index]
    if (!failed || failed.role !== 'assistant' || !failed.failed || pending.value) return
    const text = failed.failed.retryText
    const user = [...messages.value.slice(0, index)].reverse().find(item => item.role === 'user')
    const userContext = user?.context ?? null
    failed.text = ''
    failed.failed = undefined
    await runTurn(text, userContext, failed)
  }

  /** 取消进行中的请求；迟到的响应会被丢弃，该轮保留提问与重试入口。 */
  function cancel() {
    if (!pending.value) return
    cancelling.value = true
    epoch++
    controller?.abort()
    pending.value = false
    cancelling.value = false
    if (activeTarget && !activeTarget.response && !activeTarget.failed) {
      activeTarget.failed = { kind: 'cancelled', status: 0, code: 'CANCELLED', retryText: activeText }
    }
    activeTarget = undefined
  }

  /** 丢弃进行中的请求（不写失败占位），用于切换/新建/清空会话。 */
  function dropPending() {
    epoch++
    controller?.abort()
    controller = undefined
    pending.value = false
    cancelling.value = false
    activeTarget = undefined
    activeText = ''
  }

  /** 开始新对话：保留历史记录，清空当前消息与当前会话存储。 */
  function reset() {
    dropPending()
    history.startNew()
  }

  /** 打开一条历史对话；进行中的旧请求会被丢弃。 */
  function openConversation(id: string) {
    if (id === currentId.value) return true
    if (!history.open(id)) return false
    dropPending()
    return true
  }

  /** 删除一条历史对话；若删除的是当前对话则回到新对话。 */
  function removeConversation(id: string) {
    if (id === currentId.value) dropPending()
    history.remove(id)
  }

  /** 清空全部历史；当前对话作为未归档会话继续保留。 */
  function clearHistory() {
    history.clearAll()
  }

  /** 加载更多：先用同页缓存，缓存用尽后按该结果块的查询快照请求下一页。 */
  async function loadMore(index: number) {
    const item = messages.value[index]
    if (!item || item.role !== 'assistant' || item.loadingMore) return
    const query = item.response?.query
    if (!query) return
    const cards = item.cards ?? []
    const shown = item.shown ?? 0
    const cached = cards.length - shown
    if (cached > 0) {
      item.shown = shown + Math.min(FIRST_VISIBLE, cached)
      return
    }
    const total = item.response?.total ?? cards.length
    if (shown >= total) return
    item.loadingMore = true
    item.moreError = ''
    const page = item.nextPage ?? 2
    try {
      const result = await fetchExamsPage(query, page)
      const merged = dedupeCards(cards, result.items)
      item.cards = merged
      item.shown = Math.min(merged.length, shown + FIRST_VISIBLE)
      item.nextPage = page + 1
      if (result.total) item.response = { ...item.response!, total: result.total }
    } catch {
      item.moreError = 'failed'
    } finally {
      item.loadingMore = false
    }
  }

  return {
    messages, entries, currentId,
    pending, cancelling, context,
    send, retry, cancel, reset, loadMore,
    openConversation, removeConversation, clearHistory,
    historyGroups: history.groups,
    searchHistory: history.search,
  }
}
