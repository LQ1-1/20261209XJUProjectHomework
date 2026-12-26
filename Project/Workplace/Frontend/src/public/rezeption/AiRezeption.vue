<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ArrowUpRight, Bot, History, RefreshCw, RotateCcw, Send, Square, User } from '@lucide/vue'
import Toolbar from '../../shared/Toolbar.vue'
import ExamCard from '../exams/ExamCard.vue'
import CenterCard from './CenterCard.vue'
import HistorySidebar from './HistorySidebar.vue'
import { useDirectory } from '../filters/directory'
import { useRezeption } from './useRezeption'
import { describeQuery, filterHref, groupCenters, type CenterItem } from './model'

const { t, locale } = useI18n()
const { options } = useDirectory()
const {
  messages, entries, currentId, pending, cancelling,
  send, retry, cancel, reset, loadMore, openConversation, removeConversation, clearHistory,
} = useRezeption()

const input = ref('')
const editor = ref<HTMLTextAreaElement>()
const stream = ref<HTMLElement>()
const userScrolled = ref(false)
const historyOpen = ref(false)

// 桌面端默认展开侧边栏；窄屏以抽屉形式覆盖，默认收起以免挤压对话。
const desktop = typeof window !== 'undefined' && typeof window.matchMedia === 'function'
  ? window.matchMedia('(min-width: 1024px)')
  : null
historyOpen.value = desktop?.matches ?? true

function onMediaChange(event: MediaQueryListEvent) {
  historyOpen.value = event.matches
}
function onGlobalKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && historyOpen.value && !desktop?.matches) historyOpen.value = false
}
onMounted(() => {
  desktop?.addEventListener('change', onMediaChange)
  window.addEventListener('keydown', onGlobalKeydown)
  void scrollToLatest(true)
})
onBeforeUnmount(() => {
  desktop?.removeEventListener('change', onMediaChange)
  window.removeEventListener('keydown', onGlobalKeydown)
})

// 只有用户主动向上阅读较早内容时才停止自动滚动；否则新消息到达时滚到底部。
function onScroll() {
  const el = stream.value
  if (!el) return
  userScrolled.value = el.scrollHeight - el.scrollTop - el.clientHeight > 120
}
async function scrollToLatest(force = false) {
  await nextTick()
  const el = stream.value
  if (!el) return
  if (force || !userScrolled.value) el.scrollTop = el.scrollHeight
}

watch(() => messages.value.length, () => { void scrollToLatest() })
watch(pending, async value => {
  if (value) {
    userScrolled.value = false
    await scrollToLatest(true)
    return
  }
  await nextTick()
  const el = stream.value
  const reply = el?.querySelector<HTMLElement>('.assistant:last-child')
  if (el && reply && !userScrolled.value) {
    // Show the first result, not the bottom of a long stack of exam cards.
    el.scrollTop += Math.min(el.scrollHeight - el.scrollTop - el.clientHeight,
      Math.max(0, reply.getBoundingClientRect().top - el.getBoundingClientRect().top - 12))
  }
  if (document.activeElement === document.body) editor.value?.focus({ preventScroll: true })
})

function submit() {
  const text = input.value.trim()
  if (!text || pending.value) return
  input.value = ''
  userScrolled.value = false
  void send(text)
  void scrollToLatest(true)
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    submit()
  }
}

function choose(option: { name: string }) {
  if (pending.value) return
  userScrolled.value = false
  void send(option.name)
  void scrollToLatest(true)
}

function startNew() {
  reset()
  input.value = ''
  userScrolled.value = false
  if (!desktop?.matches) historyOpen.value = false
}

function selectConversation(id: string) {
  if (!openConversation(id)) return
  input.value = ''
  userScrolled.value = false
  if (!desktop?.matches) historyOpen.value = false
  void scrollToLatest(true)
}

function deleteConversation(id: string) {
  removeConversation(id)
  input.value = ''
  userScrolled.value = false
}

function clearAllHistory() {
  clearHistory()
  input.value = ''
  userScrolled.value = false
}

function retryAt(index: number) {
  userScrolled.value = false
  void retry(index)
  void scrollToLatest(true)
}

function failureText(failure: { kind: string; status: number }) {
  const key = failure.kind === 'unknown' && failure.status === 0 ? 'interrupted' : failure.kind
  return t('rezeption.errors.' + key)
}

function cardsOf(index: number) {
  const item = messages.value[index]
  return item?.cards ?? []
}
function visibleCards(index: number) {
  const item = messages.value[index]
  return cardsOf(index).slice(0, item?.shown ?? 0)
}
function centersOf(index: number) {
  const item = messages.value[index]
  return (item?.response?.items ?? []) as CenterItem[]
}
function groupsOf(index: number) {
  return groupCenters(centersOf(index))
}
function queryLabels(index: number) {
  return describeQuery(messages.value[index]?.response?.query, options.value)
}
function canLoadMore(index: number) {
  const item = messages.value[index]
  if (!item?.response || item.response.kind !== 'EXAMS') return false
  const shown = item.shown ?? 0
  const total = item.response.total ?? 0
  const cached = (item.cards?.length ?? 0) - shown
  return shown < total && (cached > 0 || shown < total)
}
function moreLabel(index: number) {
  const item = messages.value[index]
  return t('rezeption.more', { shown: item?.shown ?? 0, total: item?.response?.total ?? 0 })
}
</script>

<template>
  <div class="rezeption">
    <Toolbar />
    <div class="rezeption-workspace">
      <HistorySidebar
        v-if="historyOpen"
        :entries="entries"
        :current-id="currentId"
        @select="selectConversation"
        @remove="deleteConversation"
        @clear-all="clearAllHistory"
        @close="historyOpen = false"
      />
      <div v-if="historyOpen" class="history-scrim" aria-hidden="true" @click="historyOpen = false"></div>
      <main class="rezeption-main">
        <header class="rezeption-head">
          <div>
            <h1>{{ t('rezeption.title') }}</h1>
            <p>{{ t('rezeption.intro') }}</p>
          </div>
          <div class="head-actions">
            <button class="secondary history-toggle" type="button"
              :aria-label="t(historyOpen ? 'rezeption.history.close' : 'rezeption.history.open')"
              :aria-expanded="historyOpen" aria-controls="rezeption-history"
              :title="t(historyOpen ? 'rezeption.history.close' : 'rezeption.history.open')"
              @click="historyOpen = !historyOpen">
              <History :size="16" />
              <span class="toggle-full">{{ t('rezeption.history.title') }}</span>
              <span class="toggle-short">{{ t('rezeption.history.toggleShort') }}</span>
              <span v-if="entries.length" class="history-badge">{{ entries.length }}</span>
            </button>
            <button class="secondary" type="button" :disabled="pending || !messages.length" @click="startNew">
              <RotateCcw :size="16" />{{ t('rezeption.newChat') }}
            </button>
          </div>
        </header>

      <section ref="stream" class="stream" role="log" aria-live="polite" :aria-label="t('rezeption.conversation')" @scroll="onScroll">
        <div v-if="!messages.length" class="welcome">
          <Bot :size="34" aria-hidden="true" />
          <h2>{{ t('rezeption.welcomeTitle') }}</h2>
          <p>{{ t('rezeption.welcomeHint') }}</p>
          <div class="examples">
            <button v-for="example in [t('rezeption.example1'), t('rezeption.example2'), t('rezeption.example3'), t('rezeption.casual')]"
              :key="example" type="button" class="example" @click="input = example; submit()">
              {{ example }}
            </button>
          </div>
        </div>

        <template v-for="(item, index) in messages" :key="index">
          <article v-if="item.role === 'user'" class="turn user">
            <span class="who"><span class="avatar"><User :size="16" aria-hidden="true" /></span>{{ t('rezeption.you') }}</span>
            <p class="bubble">{{ item.text }}</p>
          </article>

          <article v-else class="turn assistant">
            <span class="who"><span class="avatar"><Bot :size="17" aria-hidden="true" /></span>{{ t('rezeption.assistant') }}</span>

            <template v-if="item.failed">
              <p class="bubble failed" role="alert">{{ failureText(item.failed) }}</p>
              <div class="fail-actions">
                <button type="button" class="secondary" :disabled="pending" @click="retryAt(index)">
                  <RefreshCw :size="15" />{{ t('rezeption.retry') }}
                </button>
                <a class="secondary link-button" :href="filterHref(item.context?.query)">
                  <ArrowUpRight :size="15" />{{ t('rezeption.useFilter') }}
                </a>
                <span v-if="item.failed.requestId" class="request-id">{{ t('rezeption.requestId', { id: item.failed.requestId }) }}</span>
              </div>
            </template>

            <template v-else-if="!item.response">
              <p class="bubble thinking">{{ t('rezeption.thinking') }}</p>
            </template>

            <template v-else>
              <p class="bubble">{{ item.response.message }}</p>

              <!-- CLARIFY -->
              <template v-if="item.response.kind === 'CLARIFY'">
                <div v-if="item.response.options?.length" class="options" role="group" :aria-label="t('rezeption.options')">
                  <button v-for="option in item.response.options" :key="option.id" type="button" class="option"
                    :disabled="pending" @click="choose(option)">
                    {{ option.name }}
                  </button>
                </div>
              </template>

              <!-- EXAMS -->
              <template v-else-if="item.response.kind === 'EXAMS'">
                <p v-if="queryLabels(index).length" class="query-line">
                  <span class="query-label">{{ t('rezeption.conditions') }}</span>
                  <span v-for="label in queryLabels(index)" :key="label" class="chip">{{ label }}</span>
                </p>
                <p class="count-line">{{ t('rezeption.found', { total: item.response.total ?? 0 }) }}</p>
                <div class="cards">
                  <ExamCard v-for="card in visibleCards(index)" :key="card.exam.id" :card="card" :directory="options" />
                </div>
                <div v-if="canLoadMore(index)" class="more">
                  <span class="shown">{{ moreLabel(index) }}</span>
                  <button type="button" class="secondary" :disabled="item.loadingMore" @click="loadMore(index)">
                    {{ item.loadingMore ? t('rezeption.loadingMore') : t('rezeption.loadMore') }}
                  </button>
                </div>
                <p v-if="item.moreError" class="inline-error" role="alert">
                  {{ t('rezeption.moreFailed') }}
                  <button type="button" class="text-link" @click="loadMore(index)">{{ t('rezeption.retry') }}</button>
                </p>
                <div class="suggest result-filter">
                  <a class="secondary link-button" :href="filterHref(item.response.query)">
                    <ArrowUpRight :size="15" />{{ t('rezeption.useFilter') }}
                  </a>
                </div>
              </template>

              <!-- CENTERS -->
              <template v-else-if="item.response.kind === 'CENTERS'">
                <p v-if="queryLabels(index).length" class="query-line">
                  <span class="query-label">{{ t('rezeption.conditions') }}</span>
                  <span v-for="label in queryLabels(index)" :key="label" class="chip">{{ label }}</span>
                </p>
                <div v-for="group in groupsOf(index)" :key="group.cityId" class="center-group">
                  <h3 class="group-title">{{ group.cityName }} · {{ group.countryName }}</h3>
                  <CenterCard v-for="site in group.items" :key="site.centerId" :item="site" :query="item.response.query" />
                </div>
                <p class="city-directory">{{ t('rezeption.cityDirectoryNote') }}</p>
              </template>

              <!-- EMPTY -->
              <template v-else-if="item.response.kind === 'EMPTY'">
                <p v-if="queryLabels(index).length" class="query-line">
                  <span class="query-label">{{ t('rezeption.conditions') }}</span>
                  <span v-for="label in queryLabels(index)" :key="label" class="chip">{{ label }}</span>
                </p>
                <div v-if="item.response.suggestion" class="suggest">
                  <button type="button" class="secondary" :disabled="pending" @click="choose({ name: item.response.suggestion! })">
                    {{ t('rezeption.trySuggestion', { suggestion: item.response.suggestion }) }}
                  </button>
                  <a class="secondary link-button" :href="filterHref(item.response.query)">
                    <ArrowUpRight :size="15" />{{ t('rezeption.useFilter') }}
                  </a>
                </div>
                <div v-else class="suggest">
                  <a class="secondary link-button" :href="filterHref(item.response.query)">
                    <ArrowUpRight :size="15" />{{ t('rezeption.useFilter') }}
                  </a>
                </div>
              </template>

              <!-- Casual replies have no filter actions. -->
              <template v-else-if="item.response.kind === 'OUT_OF_SCOPE' || item.response.kind === 'RESET'">
                <div class="suggest">
                  <a class="secondary link-button" :href="filterHref(item.response.query)">
                    <ArrowUpRight :size="15" />{{ t('rezeption.useFilter') }}
                  </a>
                </div>
              </template>
            </template>
          </article>
        </template>
      </section>

      <form class="composer" @submit.prevent="submit">
        <label class="sr-only" for="rezeption-input">{{ t('rezeption.inputLabel') }}</label>
        <textarea ref="editor" id="rezeption-input" v-model="input" rows="1" maxlength="500"
          :placeholder="t('rezeption.placeholder')" :readonly="pending" @keydown="onKeydown"></textarea>
        <button v-if="pending" type="button" class="secondary" :disabled="cancelling" @click="cancel">
          <Square :size="15" />{{ t('rezeption.stop') }}
        </button>
        <button v-else type="submit" class="primary" :disabled="!input.trim()">
          <Send :size="16" />{{ t('rezeption.send') }}
        </button>
      </form>
      <p class="disclaimer">{{ t('rezeption.disclaimer') }}</p>
      </main>
    </div>
  </div>
</template>

<style scoped>
.rezeption { height: 100dvh; min-height: 480px; display: flex; flex-direction: column; overflow: hidden; }
.rezeption-workspace { flex: 1; min-height: 0; display: flex; align-items: stretch; }
.rezeption-workspace > .history-panel { height: 100%; }
.history-scrim { display: none; }
.rezeption-main { flex: 1; min-width: 0; width: 100%; max-width: 900px; margin-inline: auto; min-height: 0; display: flex; flex-direction: column; padding: 26px clamp(16px, 3.2vw, 28px) 24px; }
.rezeption-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; flex-wrap: wrap; padding-bottom: 16px; border-bottom: 2px solid var(--ink); }
.rezeption-head > div { min-width: 0; }
.head-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; flex: none; }
.history-toggle { position: relative; }
.toggle-short { display: none; }
.history-badge { display: inline-flex; align-items: center; justify-content: center; min-width: 18px; height: 18px; padding: 0 5px; border-radius: 9px;
  background: color-mix(in srgb, var(--blue) 13%, transparent); color: var(--blue); font-size: 11px; font-weight: 700; line-height: 1; }
.rezeption-head h1 { font-size: clamp(28px, 4vw, 40px); letter-spacing: -.04em; line-height: 1.1; }
.rezeption-head h1::after { content: ''; display: inline-block; background: var(--red); width: .16em; height: .16em; margin-left: .09em; }
.rezeption-head p { color: var(--muted); margin-top: 8px; font-size: 15px; max-width: 620px; }
.secondary { display: inline-flex; align-items: center; justify-content: center; gap: 6px; border: 1px solid var(--edge); background: var(--field); padding: 8px 14px; border-radius: 10px; font-size: 14px; min-height: 40px; }
.secondary:enabled:hover { border-color: var(--blue); color: var(--blue); }
.link-button { text-decoration: none; color: var(--ink); }
.link-button:hover { color: var(--blue); border-color: var(--blue); }
.stream { flex: 1; min-height: 0; overflow-y: auto; padding: 20px 8px; display: flex; flex-direction: column; gap: 20px; overscroll-behavior: contain; scrollbar-width: thin; scrollbar-color: var(--edge) transparent; }
.turn { display: flex; flex-direction: column; align-items: flex-start; flex: none; min-width: 0; gap: 8px; }
.turn > * { min-width: 0; max-width: 100%; overflow-wrap: anywhere; }
.turn.user { align-items: flex-end; }
.turn :is(.cards, .center-group, .more) { width: 100%; }
.welcome { text-align: center; margin-block: auto; padding: 18px 0; color: var(--muted); }
.welcome svg { color: var(--blue); background: color-mix(in srgb, var(--blue) 9%, transparent); padding: 12px; width: 58px; height: 58px; border-radius: 20px; }
.welcome h2 { justify-content: center; color: var(--ink); font-size: 22px; margin-top: 12px; }
.welcome p { margin-top: 8px; font-size: 15px; }
.examples { display: flex; flex-wrap: wrap; justify-content: center; gap: 10px; margin-top: 22px; }
.example { border-radius: 20px; border: 1px solid var(--edge); background: var(--field); padding: 9px 14px; font-size: 14px; }
.example:hover { border-color: var(--blue); color: var(--blue); }
.who { display: inline-flex; align-items: center; gap: 8px; font-size: 13px; font-weight: 600; color: var(--muted); }
.user .who { flex-direction: row-reverse; }
.avatar { display: grid; place-items: center; width: 28px; height: 28px; border-radius: 50%; background: var(--ink); color: var(--paper); }
.user .avatar { background: color-mix(in srgb, var(--blue) 12%, var(--paper)); color: var(--blue); }
.turn .bubble { max-width: min(78%, 64ch); padding: 12px 16px; margin: 0; line-height: 1.65; white-space: pre-wrap; overflow-wrap: anywhere; font-size: 16px; }
.user .bubble { color: var(--paper); background: var(--blue); border-radius: 18px 4px 18px 18px; }
.assistant .bubble { background: var(--field); border: 1px solid var(--line); border-radius: 4px 18px 18px; box-shadow: 0 2px 4px #12162406; }
.bubble.thinking { color: var(--muted); }
.bubble.failed { color: var(--warning); }
.fail-actions, .suggest { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-top: 4px; }
.request-id { font-size: 12px; color: var(--muted); }
.options { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 4px; }
.option { border-radius: 20px; color: var(--blue); border: 1px solid var(--line); background: var(--field); padding: 8px 16px; font-size: 14px; font-weight: 500; }
.option:enabled:hover { background: var(--ink); color: var(--paper); }
.query-line { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin: 2px 0 0; font-size: 13px; }
.query-label { color: var(--muted); margin-right: 2px; }
.chip { border: 1px solid var(--line); background: var(--field); padding: 2px 8px; font-size: 12px; }
.count-line { font-size: 13px; color: var(--muted); margin: 2px 0 0; }
.cards { display: grid; gap: 0; }
.cards :deep(.exam-card) { margin-top: 12px; }
.more { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-top: 14px; }
.shown { font-size: 13px; color: var(--muted); }
.inline-error { color: var(--warning); font-size: 13px; }
.text-link { color: var(--blue); text-decoration: underline; font-size: 13px; }
.center-group + .center-group { margin-top: 16px; }
.group-title { font-size: 15px; margin: 12px 0 8px; color: var(--muted); letter-spacing: .02em; }
.center-group :deep(.center-card + .center-card) { margin-top: 10px; }
.city-directory { font-size: 13px; color: var(--muted); margin-top: 12px; }
.composer { display: flex; align-items: flex-end; gap: 10px; padding: 10px; border: 1px solid var(--edge); background: var(--field); border-radius: 18px; box-shadow: 0 4px 16px #16191c08; }
.composer:focus-within { border-color: var(--blue); box-shadow: 0 0 0 2px color-mix(in srgb, var(--blue) 14%, transparent); }
.composer textarea { min-width: 0; flex: 1; min-height: 44px; max-height: 128px; resize: none; border: none; outline: none; color: var(--ink); background: transparent; padding: 9px 6px; font: inherit; field-sizing: content; }
.composer .primary { margin: 0; padding: 10px 18px; display: inline-flex; align-items: center; gap: 6px; min-height: 44px; background: var(--blue); color: var(--paper); border-radius: 12px; }
.composer .primary:enabled:hover { background: var(--ink); }
.disclaimer { font-size: 12px; color: var(--muted); margin-top: 6px; }
.sr-only { position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; border: 0; }
@media (max-width: 1023px) {
  .rezeption-workspace { position: relative; }
  .history-scrim { display: block; position: fixed; inset: 0; z-index: 20; background: #10131b66; }
  .rezeption-workspace > .history-panel { z-index: 30; }
}
@media (max-width: 740px) {
  .rezeption-main { padding-top: 18px; padding-inline: 16px; padding-bottom: max(10px, env(safe-area-inset-bottom)); }
  .rezeption-head { flex-wrap: nowrap; gap: 6px; padding-bottom: 12px; align-items: center; }
  .rezeption-head p { display: none; }
  .head-actions { gap: 4px; }
  .head-actions .secondary { padding: 8px 10px; font-size: 13px; min-height: 38px; }
  .rezeption-head .history-toggle { gap: 4px; padding-right: 14px; }
  .rezeption-head .history-toggle .toggle-full { display: none; }
  .rezeption-head .history-toggle .toggle-short { display: inline; }
  .rezeption-head .history-toggle .history-badge { margin-left: 1px; }
  .stream { padding: 14px 2px; gap: 16px; }
  .turn .bubble { max-width: 88%; padding: 10px 13px; }
  .welcome { padding: 8px 0; }
  .examples { margin-top: 14px; gap: 6px; }
  .example { padding: 7px 10px; }
  .composer { padding: 6px; gap: 4px; }
  .composer .primary, .composer .secondary { padding: 9px 12px; }
  .rezeption-head h1 { font-size: 26px; }
}
</style>
