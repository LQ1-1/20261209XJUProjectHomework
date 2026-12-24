<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Pencil, Plus, X } from '@lucide/vue'
import { api } from '../access/session'
import { useAction, useRead } from '../requests'
import Editor from '../Editor.vue'
import Feedback from '../Feedback.vue'
import { adminTime } from '../../shared/dates'
import type { Center, Catalog } from './model'
import {
  associationPayload, associationRow, emptyAssociation, levelOptions, validateAssociation,
  type Association, type AssociationRow,
} from './associations'

/**
 * F04/B02 · 考点–考试关联维护。
 * 对应接口：GET/POST /admin/geography/centers/{centerId}/exam-associations、
 * PUT .../{id}；字段与约束见 Project/doc/AI_REZEPTION_API.md 第 3 节。
 * 只维护带官方证据的关联，停用使用 PUT（enabled=false），不物理删除。
 */
const props = defineProps<{ center: Center }>()
const emit = defineEmits<{ close: [] }>()
const { t, locale } = useI18n()
const dialog = ref<HTMLDialogElement>()

const { data, pending, error, reload } = useRead<Association[]>(() =>
  'geography/centers/' + props.center.id + '/exam-associations')
const catalog = useRead<Catalog>(() => 'catalog')
const types = computed(() => catalog.data.value?.types ?? [])
const levels = computed(() => catalog.data.value?.levels ?? [])

const form = ref<AssociationRow>()
const editing = ref<Association>()
const formError = ref('')
const validating = ref(false)
const saved = ref(false)
const { busy, error: actionError, run } = useAction()

onMounted(() => dialog.value?.showModal())

function typeName(typeId: number) {
  return types.value.find(item => item.id === typeId)?.name ?? '#' + typeId
}
function levelName(levelId: number | null) {
  if (levelId == null) return t('admin.noLevel')
  return levels.value.find(level => level.id === levelId)?.name ?? '#' + levelId
}
function levelChoices(row: AssociationRow | undefined) {
  const type = types.value.find(item => item.id === row?.typeId)
  return levelOptions(type, levels.value)
}
function typeChanged() {
  const row = form.value
  if (!row) return
  const choices = levelChoices(row)
  if (choices.length === 0) row.levelId = null
  else if (row.levelId == null || !choices.some(level => level.id === row.levelId)) row.levelId = choices[0]!.id
}
function open(row?: Association) {
  formError.value = ''
  saved.value = false
  editing.value = row
  form.value = row ? associationRow(row) : emptyAssociation()
}
function finish() {
  form.value = undefined
  editing.value = undefined
}
function submit() {
  const row = form.value
  if (!row) return
  const type = types.value.find(item => item.id === row.typeId)
  const problem = validateAssociation(row, type)
  if (problem) { formError.value = t('admin.' + problem); return }
  const payload = associationPayload(row, editing.value)
  if (!payload) { formError.value = t('admin.invalid'); return }
  validating.value = true
  run(async () => {
    const base = 'geography/centers/' + props.center.id + '/exam-associations'
    await api(base + (editing.value ? '/' + editing.value.id : ''), editing.value ? 'PUT' : 'POST', payload)
    finish()
    saved.value = true
    reload()
  }).finally(() => { validating.value = false })
}
function closePanel() {
  if (busy.value || validating.value) return
  emit('close')
}
</script>

<template>
  <dialog ref="dialog" class="wide" :aria-label="t('admin.examAssociations')" @cancel.prevent="closePanel">
    <form @submit.prevent="submit">
      <div class="row">
        <h2>{{ t('admin.examAssociations') }} · {{ center.name }}</h2>
        <button type="button" :aria-label="t('close')" :disabled="busy || validating" @click="closePanel"><X /></button>
      </div>
      <fieldset :disabled="busy || validating" class="stack">
        <p>{{ t('admin.associationsHint') }}</p>
        <Feedback :error="error" :pending="pending" :retry="reload" />
        <p v-if="saved" role="status">{{ t('admin.saved') }}</p>
        <p v-if="data && !data.length && !pending" class="muted">{{ t('admin.noAssociations') }}</p>
        <div v-for="row in data" :key="row.id" class="record">
          <div>
            <strong>{{ typeName(row.typeId) }}<template v-if="row.levelId != null"> · {{ levelName(row.levelId) }}</template></strong>
            <p>#{{ row.id }} · {{ t(row.enabled ? 'admin.enabled' : 'admin.disabled') }}
              · {{ t('admin.verifiedAt') }} {{ adminTime(row.verifiedAt, 'UTC') }} UTC</p>
            <p><a :href="row.sourceUrl" target="_blank" rel="noopener noreferrer">{{ row.sourceUrl }}</a></p>
          </div>
          <button type="button" @click="open(row)"><Pencil :size="16" />{{ t('admin.edit') }}</button>
        </div>
        <div v-if="form" class="batch">
          <h3>{{ t(editing ? 'admin.edit' : 'admin.add') }} · {{ t('admin.examAssociations') }}</h3>
          <div class="fields">
            <label>{{ t('admin.examType') }}
              <select v-model="form.typeId" required @change="typeChanged">
                <option :value="null" disabled>{{ t('admin.choose') }}</option>
                <option v-for="item in types" :key="item.id" :value="item.id">{{ item.name }}</option>
              </select>
            </label>
            <label>{{ t('admin.level') }}
              <select v-model="form.levelId" :disabled="!levelChoices(form).length">
                <option :value="null">{{ levelChoices(form).length ? t('admin.choose') : t('admin.noLevel') }}</option>
                <option v-for="level in levelChoices(form)" :key="level.id" :value="level.id">{{ level.name }}</option>
              </select>
            </label>
            <label>{{ t('admin.evidenceUrl') }}
              <input v-model.trim="form.sourceUrl" type="url" required maxlength="1024" placeholder="https://">
            </label>
            <label>{{ t('admin.verifiedAtUtc') }}
              <input v-model="form.verifiedAt" type="datetime-local" required>
            </label>
          </div>
          <label><input v-model="form.enabled" type="checkbox">{{ t('admin.enabled') }}</label>
          <p class="muted">{{ t('admin.associationNote') }}</p>
          <p v-if="formError" role="alert">{{ formError }}</p>
          <Feedback :error="actionError" />
          <div class="actions">
            <button type="button" :disabled="busy" @click="finish">{{ t('admin.cancel') }}</button>
            <button class="primary" type="submit" :disabled="busy">{{ t('admin.save') }}</button>
          </div>
        </div>
        <div v-else class="actions">
          <button type="button" class="primary" @click="open()"><Plus :size="17" />{{ t('admin.addAssociation') }}</button>
        </div>
      </fieldset>
      <div class="commit">
        <div class="actions">
          <button type="button" :disabled="busy || validating" @click="closePanel">{{ t('close') }}</button>
        </div>
      </div>
    </form>
  </dialog>
</template>

<style scoped>
.batch { margin-top: 6px; }
.batch h3 { font-size: 16px; margin-bottom: 12px; }
.batch .actions { justify-content: flex-end; }
.muted { color: var(--muted); font-size: 14px; }
a { overflow-wrap: anywhere; }
/* 窄屏下弹窗内容较高：让提交/关闭按钮区保持可见，避免被裁掉。 */
@media (max-width: 600px) {
  dialog { max-height: 92dvh; overflow-y: auto; }
  dialog fieldset { min-width: 0; }
  dialog fieldset .actions { flex-wrap: wrap; }
}
</style>
