<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { api } from '../access/session'
import Editor from '../Editor.vue'
import { useAction } from '../requests'
import { rights, type Plan } from './model'

const props = defineProps<{ plan: Plan }>()
const emit = defineEmits<{ saved: [value: Plan]; close: [] }>()
const { t } = useI18n()
const { busy, error, run } = useAction()
const { id, version, draft, draftPermission } = props.plan
const form = ref({
  access: false, extract: false, storage: false, display: false, evidence: '', restrictions: '',
  minimumDays: draftPermission?.minimumDays ?? 1,
})
const until = ref('')
function submit() {
  const expiresAt = until.value ? until.value + ':00Z' : null
  if (expiresAt && Date.parse(expiresAt) <= Date.now()) { error.value = 'pastExpiry'; return }
  run(async () => {
    const saved = await api<Plan>('sources/' + id + '/review', 'POST', { ...form.value, version, expiresAt })
    emit('saved', saved)
  })
}
</script>

<template>
  <Editor :title="t('src.review')" :busy="busy" :error="error" @close="emit('close')" @save="submit">
    <strong>{{ draft?.settings.requestUrl }} · {{ draft?.settings.countryFilter }}</strong>
    <p v-if="draft?.settings.rules.pageParam">
      {{ t('src.grantPages', { key: draft.settings.rules.pageParam, max: draft.settings.rules.maxPages }) }}
    </p>
    <p v-if="draft?.settings.rules.adapter">{{ t('src.sgHint') }}</p>
    <p>{{ t('src.grantHint') }}</p>
    <label v-for="key in rights" :key="key"><input type="checkbox" v-model="form[key]">{{ t('src.' + key) }}</label>
    <label>{{ t('src.evidence') }}<textarea required maxlength="2000" v-model.trim="form.evidence" rows="3"></textarea></label>
    <label>{{ t('src.restrictions') }}<textarea required maxlength="2000" v-model.trim="form.restrictions" rows="3"></textarea></label>
    <label>{{ t('src.minimum') }}<input type="number" min="1" step="1" required v-model="form.minimumDays"></label>
    <label>{{ t('src.expires') }}<input type="datetime-local" v-model="until"></label>
    <p v-if="!rights.every(key => form[key]) || form.minimumDays > plan.scope.intervalDays" class="caution">
      {{ t('src.restricted') }}
    </p>
  </Editor>
</template>
