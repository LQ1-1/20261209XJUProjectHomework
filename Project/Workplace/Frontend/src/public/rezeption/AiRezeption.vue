<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ArrowUpRight, Bot, RefreshCw, RotateCcw, Send, Square, User } from '@lucide/vue'
import Toolbar from '../../shared/Toolbar.vue'
import ExamCard from '../exams/ExamCard.vue'
import CenterCard from './CenterCard.vue'
import { useDirectory } from '../filters/directory'
import { useRezeption } from './useRezeption'
import { describeQuery, filterHref, groupCenters, type CenterItem } from './model'

const { t, locale } = useI18n()
const { options } = useDirectory()
const { messages, pending, cancelling, send, retry, cancel, reset, loadMore } = useRezeption()

const input = ref('')
const stream = ref<HTMLElement>()
const userScrolled = ref(false)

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
watch(pending, value => { if (value) { userScrolled.value = false; void scrollToLatest(true) } })

onMounted(() => { void scrollToLatest(true) })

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
    <main class="wrap rezeption-main">
      <header class="rezeption-head">
        <div>
          <h1>{{ t('rezeption.title') }}</h1>
          <p>{{ t('rezeption.intro') }}</p>
        </div>
        <button class="secondary" type="button" :disabled="pending || !messages.length" @click="startNew">
          <RotateCcw :size="16" />{{ t('rezeption.newChat') }}
        </button>
      </header>

      <section ref="stream" class="stream" aria-live="polite" aria-label="Conversation" @scroll="onScroll">
        <div v-if="!messages.length" class="welcome">
          <Bot :size="34" aria-hidden="true" />
          <h2>{{ t('rezeption.welcomeTitle') }}</h2>
          <p>{{ t('rezeption.welcomeHint') }}</p>
          <div class="examples">
            <button v-for="example in [t('rezeption.example1'), t('rezeption.example2'), t('rezeption.example3')]"
              :key="example" type="button" class="example" @click="input = example; submit()">
              {{ example }}
            </button>
          </div>
        </div>

        <template v-for="(item, index) in messages" :key="index">
          <article v-if="item.role === 'user'" class="message user">
            <span class="who"><User :size="14" aria-hidden="true" />{{ t('rezeption.you') }}</span>
            <p class="bubble">{{ item.text }}</p>
          </article>

          <article v-else class="message assistant">
            <span class="who"><Bot :size="14" aria-hidden="true" />{{ t('rezeption.assistant') }}</span>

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

              <!-- OUT_OF_SCOPE / RESET -->
              <template v-else>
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
        <textarea id="rezeption-input" v-model="input" rows="2" maxlength="500"
          :placeholder="t('rezeption.placeholder')" :disabled="pending" @keydown="onKeydown"></textarea>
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
</template>

<style scoped>
.rezeption { min-height: 100vh; display: flex; flex-direction: column; }
.rezeption-main { flex: 1; display: flex; flex-direction: column; padding-top: 26px; padding-bottom: 24px; max-width: 860px; }
.rezeption-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; flex-wrap: wrap; padding-bottom: 16px; border-bottom: 2px solid var(--ink); }
.rezeption-head h1 { font-size: clamp(28px, 4vw, 40px); letter-spacing: -.04em; line-height: 1.1; }
.rezeption-head h1::after { content: ''; display: inline-block; background: var(--red); width: .16em; height: .16em; margin-left: .09em; }
.rezeption-head p { color: var(--muted); margin-top: 8px; font-size: 15px; max-width: 620px; }
.secondary { display: inline-flex; align-items: center; justify-content: center; gap: 6px; border: 1px solid var(--edge); background: var(--field); padding: 8px 14px; font-size: 14px; min-height: 40px; }
.secondary:enabled:hover { border-color: var(--blue); color: var(--blue); }
.link-button { text-decoration: none; color: var(--ink); }
.link-button:hover { color: var(--blue); border-color: var(--blue); }
.stream { flex: 1; overflow-y: auto; padding: 22px 4px 12px; display: flex; flex-direction: column; gap: 22px; max-height: calc(100vh - 300px); min-height: 300px; overscroll-behavior: contain; }
/* 主题的 .message 用于结果区空状态（居中大标题），这里限定为对话气泡的局部样式。 */
.message { display: grid; gap: 8px; text-align: start; padding: 0; }
.message h2 { justify-content: flex-start; }
.welcome { text-align: center; padding: 46px 0 30px; color: var(--muted); }
.welcome svg { color: var(--blue); }
.welcome h2 { justify-content: center; color: var(--ink); font-size: 22px; margin-top: 12px; }
.welcome p { margin-top: 8px; font-size: 15px; }
.examples { display: flex; flex-wrap: wrap; justify-content: center; gap: 10px; margin-top: 22px; }
.example { border: 1px solid var(--edge); background: var(--field); padding: 9px 14px; font-size: 14px; }
.example:hover { border-color: var(--blue); color: var(--blue); }
.who { display: inline-flex; align-items: center; gap: 6px; font-size: 12px; font-weight: 700; letter-spacing: .04em; text-transform: uppercase; color: var(--muted); }
.message.user .who { color: var(--blue); }
.bubble { margin: 0; font-size: 15px; line-height: 1.55; white-space: pre-line; overflow-wrap: anywhere; }
.message.user .bubble { background: var(--field); border: 1px solid var(--line); border-left: 4px solid var(--blue); padding: 12px 16px; }
.message.assistant .bubble { padding: 2px 0; }
.bubble.thinking { color: var(--muted); }
.bubble.failed { color: var(--warning); }
.fail-actions, .suggest { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-top: 4px; }
.request-id { font-size: 12px; color: var(--muted); }
.options { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 4px; }
.option { border: 1px solid var(--ink); background: var(--field); padding: 8px 16px; font-size: 14px; font-weight: 500; }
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
.center-group :deep(.center-card) + :deep(.center-card) { margin-top: 10px; }
.city-directory { font-size: 13px; color: var(--muted); margin-top: 12px; }
.composer { position: sticky; bottom: 0; display: flex; align-items: flex-end; gap: 10px; padding: 14px 0 8px; background: var(--paper); border-top: 1px solid var(--line); }
.composer textarea { flex: 1; min-height: 54px; max-height: 150px; resize: vertical; border: 1px solid var(--edge); background: var(--field); color: var(--ink); padding: 10px 12px; font: inherit; font-size: 15px; }
.composer textarea:focus { border-color: var(--ink); outline: none; }
.composer .primary { margin: 0; padding: 10px 18px; display: inline-flex; align-items: center; gap: 6px; min-height: 42px; }
.disclaimer { font-size: 12px; color: var(--muted); margin-top: 6px; }
.sr-only { position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; border: 0; }
@media (max-width: 740px) {
  .rezeption-main { padding-top: 18px; width: 92%; }
  .stream { max-height: calc(100vh - 280px); padding-top: 16px; }
  .composer { flex-wrap: nowrap; }
  .composer textarea { min-height: 48px; }
  .composer .primary, .composer .secondary { padding: 9px 12px; }
  .rezeption-head h1 { font-size: 26px; }
}
</style>
