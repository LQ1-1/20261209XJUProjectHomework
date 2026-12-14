<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import { ChevronDown, Search } from '@lucide/vue'
import type { Option } from './directory'

const { t } = useI18n()
const props = defineProps<{
  label: string
  options: Option[]
  counts?: Record<string, number>
  selected: string[]
  pending: boolean
}>()
const emit = defineEmits<{ change: [ids: string[]] }>()
const panelId = useId()
const root = ref<HTMLDivElement>()
const trigger = ref<HTMLButtonElement>()
const search = ref<HTMLInputElement>()
const open = ref(false)
const above = ref(false)
const term = ref('')
const entries = computed(() => {
  const options = new Map(props.options.map(o => [o.id, o]))
  // Keep a shared link's unavailable IDs removable even if a dictionary was disabled.
  for (const id of props.selected) {
    if (!options.has(id)) options.set(id, { id, name: '#' + id })
  }
  return options
})
const summary = computed(() => props.selected.map(id => entries.value.get(id)?.name).join(', '))
const normalize = (text: string) => text.normalize('NFC').toLowerCase()
const matches = computed(() => {
  const key = normalize(term.value.trim())
  return [...entries.value.values()].filter(o =>
    normalize([o.name, o.terms, o.context].join(' ')).includes(key),
  ).map(o => ({
    ...o, checked: props.selected.includes(o.id),
    count: props.counts ? props.counts[o.id] ?? 0 : undefined,
  })).sort((a, b) => Number(a.count === 0) - Number(b.count === 0))
})

function close(restoreFocus = false) {
  open.value = false
  document.removeEventListener('pointerdown', outside)
  document.removeEventListener('focusin', outside)
  if (restoreFocus) trigger.value?.focus()
}
function escape(event: KeyboardEvent) {
  if (!open.value) return
  event.preventDefault()
  event.stopPropagation()
  close(true)
}
function outside(event: Event) {
  if (!root.value?.contains(event.target as Node)) close()
}
async function toggle() {
  if (open.value) return close()
  term.value = ''
  const rect = trigger.value!.getBoundingClientRect()
  above.value = innerHeight - rect.bottom < 300 && rect.top > innerHeight - rect.bottom
  open.value = true
  document.addEventListener('pointerdown', outside)
  document.addEventListener('focusin', outside)
  await nextTick()
  search.value?.focus({ preventScroll: true })
}
function toggleOption(id: string) {
  emit('change', props.selected.includes(id)
    ? props.selected.filter(value => value !== id)
    : [...props.selected, id])
}
onUnmounted(() => close())
</script>

<template>
  <div ref="root" class="facet" @keydown.esc="escape">
    <span>{{ label }}</span>
    <button ref="trigger" class="facet-toggle" :class="{ chosen: selected.length }"
      :aria-label="label" :aria-controls="open ? panelId : undefined" :aria-expanded="open"
      :title="summary || label" @click="toggle">
      <span>{{ summary || t('any') }}</span>
      <b v-if="selected.length > 1">{{ selected.length }}</b>
      <ChevronDown :size="16" />
    </button>
    <div v-if="open" :id="panelId" role="group" :aria-label="label" class="facet-menu" :class="{ above }">
      <div class="facet-search">
        <Search :size="16" />
        <input ref="search" v-model="term" type="search" :placeholder="t('search')" :aria-label="t('search')">
        <button v-if="selected.length" @click="emit('change', [])">{{ t('clear') }}</button>
      </div>
      <div class="facet-list">
        <label v-for="o in matches" :key="o.id">
          <input type="checkbox" :checked="o.checked" :aria-label="o.name"
            :disabled="!o.checked && (o.count === 0 || pending)" @change="toggleOption(o.id)">
          <span>{{ o.name }}<small v-if="o.context">{{ o.context }}</small></span>
          <span v-if="o.count !== undefined" class="option-count">{{ o.count }}</span>
        </label>
        <p v-if="!matches.length">{{ t('noOptions') }}</p>
      </div>
    </div>
  </div>
</template>
