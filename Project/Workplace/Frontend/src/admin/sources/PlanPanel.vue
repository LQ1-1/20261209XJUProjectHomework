<script setup lang="ts">
import { computed, onUnmounted, ref, shallowRef } from 'vue'
import { useI18n } from 'vue-i18n'
import { RefreshCw } from '@lucide/vue'
import { api } from '../access/session'
import { message, useAction } from '../requests'
import { useDisplayZone } from '../time'
import { adminTime } from '../../shared/dates'
import Feedback from '../Feedback.vue'
import Editor from '../Editor.vue'
import Changes from './Changes.vue'
import DraftEditor from './DraftEditor.vue'
import ReviewEditor from './ReviewEditor.vue'
import SamplePanel from './SamplePanel.vue'
import DispatchInfo from './DispatchInfo.vue'
import EvidencePanel from './EvidencePanel.vue'
import SnapshotInfo from './SnapshotInfo.vue'
import { blocked, verified, remaining, type Directory, type Dispatch, type Plan, type Template, type Task } from './model'

const props = defineProps<{ plan: Plan; country: string; templates?: Template[]; directory?: Directory }>()
const emit = defineEmits<{ update: [value: Plan] }>()
const { t } = useI18n()
const base = 'sources/' + props.plan.id
const now = ref(Date.now())
const clock = setInterval(() => { now.value = Date.now() }, 1000)
const { busy, error, run } = useAction()
const dispatch = shallowRef<Dispatch>()
const loading = ref(false)
const dispatchError = ref('')
const notice = ref('')
const taskId = ref<number>()
const evidenceOpen = ref(false)
const sampleOpen = ref(false)
type Action = 'discard' | 'publish' | 'revoke' | 'enable' | 'disable' | 'resume' | 'ignore' | 'ONLINE_TEST' | 'COLLECTION'
const modal = ref<Action | 'editDraft' | 'review'>()
const editing = shallowRef<Plan>(props.plan)
const upgrade = computed(() => {
  const { live, availableTemplate, ignoredVersion } = props.plan
  return live?.input.templateVersion && availableTemplate && availableTemplate.version > live.input.templateVersion &&
    ignoredVersion !== availableTemplate.version ? availableTemplate : null
})
const draftReason = computed(() => blocked(props.plan.scope, props.plan.draft, props.plan.draftPermission, now.value))
const liveReason = computed(() => blocked(props.plan.scope, props.plan.live, props.plan.livePermission, now.value))
const canPublish = computed(() => !draftReason.value && verified(props.plan.draft))
const canEnable = computed(() => !liveReason.value && verified(props.plan.live))
const paused = computed(() => dispatch.value?.state.schedule?.pausedReason)
const canTest = computed(() => !loading.value && !draftReason.value && dispatch.value?.processorReady &&
  !remaining(dispatch.value.state.onlineTest, now.value))
const canCollect = computed(() => !loading.value && canEnable.value && props.plan.enabled && !paused.value &&
  dispatch.value?.processorReady && !remaining(dispatch.value.state.collection, now.value))

// Poll local task state only after an explicit trigger. Never retry the trigger itself.
let poll: ReturnType<typeof setTimeout> | undefined
let generation = 0
onUnmounted(() => { generation++; clearTimeout(poll); clearInterval(clock) })
async function refresh(readPlan = true, attempts = 0) {
  const current = ++generation
  clearTimeout(poll)
  loading.value = true
  dispatchError.value = ''
  try {
    const status = await api<Dispatch>(base + '/dispatch')
    if (current !== generation) return
    dispatch.value = status
    const task = status.state.recent.find(task => task.id === taskId.value)
    if (attempts && (!task || ['PENDING', 'RUNNING'].includes(task.status))) {
      poll = setTimeout(() => refresh(true, attempts - 1), 2500)
    } else if (readPlan) {
      const updated = await api<Plan>(base)
      if (current !== generation || updated.version < props.plan.version) return
      const changed = updated.version !== props.plan.version
      emit('update', updated)
      if (changed) refresh(false)
    }
  } catch (e) {
    if (current === generation) {
      dispatch.value = undefined
      dispatchError.value = message(e)
    }
  } finally {
    if (current === generation) loading.value = false
  }
}
refresh(false)

function open(action: typeof modal.value) {
  editing.value = props.plan
  error.value = notice.value = ''
  modal.value = action
}
function saved(row: Plan) {
  modal.value = undefined
  notice.value = 'saved'
  emit('update', row)
  dispatch.value = undefined
  refresh(false)
}
function submit() {
  const action = modal.value
  const { version, availableTemplate } = editing.value
  run(async () => {
    switch (action) {
      case 'discard':
        saved(await api(base + '/draft?version=' + version, 'DELETE'))
        break
      case 'ignore':
        saved(await api(base + '/ignore', 'POST', { version, templateVersion: availableTemplate?.version }))
        break
      case 'publish': case 'revoke':
        saved(await api(base + '/' + action, 'POST', { version }))
        break
      case 'enable': case 'disable': case 'resume':
        saved(await api(base, 'PATCH', { version, enabled: action !== 'disable' }))
        break
      case 'ONLINE_TEST': case 'COLLECTION': {
        let task: Task
        try {
          task = await api<Task>(base + '/dispatch/' + action, 'POST', { version })
        } catch (e) {
          refresh()
          throw e
        }
        taskId.value = task.id
        modal.value = undefined
        notice.value = 'queued'
        refresh(true, 12)
      }
    }
  })
}
const { zone: displayZone } = useDisplayZone()
</script>

<template>
  <div class="stack plan">
    <div class="row">
      <div>
        <h2>{{ plan.live?.input.name || plan.draft?.input.name || '#' + plan.id }} · v{{ plan.version }}</h2>
        <p>{{ t('src.citation') }} · {{ plan.sourceUrl }}</p>
        <p>{{ t(plan.enabled ? 'admin.enabled' : 'admin.disabled') }} · {{ t('src.' + (plan.verification || 'unpublished')) }}</p>
      </div>
      <button :disabled="loading" @click="refresh()"><RefreshCw :size="16" />{{ t('src.sync') }}</button>
    </div>
    <p v-if="notice" role="status">{{ notice === 'queued' ? t('src.queued', { n: taskId }) : t('admin.saved') }}</p>
    <div v-if="upgrade">
      <details>
        <summary>{{ t('src.upgrade') }} · {{ upgrade.id }} v{{ upgrade.version }}</summary>
        <Changes :before="plan.live?.settings" :after="upgrade.defaults" />
        <div class="actions">
          <button @click="open('ignore')">{{ t('src.ignore') }}</button>
          <button :disabled="!templates" @click="open('editDraft')">{{ t('src.editDraft') }}</button>
        </div>
      </details>
    </div>
    <div class="pair">
      <SnapshotInfo :label="t('src.live')" :config="plan.live" :grant="plan.livePermission" :reason="liveReason" />
      <SnapshotInfo :label="t('src.draft')" :config="plan.draft" :grant="plan.draftPermission" :reason="draftReason" />
    </div>
    <button v-if="plan.live" class="sample-toggle" :aria-expanded="evidenceOpen" @click="evidenceOpen = !evidenceOpen">
      {{ t('src.checkSource') }} <span aria-hidden="true">{{ evidenceOpen ? '−' : '+' }}</span>
    </button>
    <EvidencePanel v-if="plan.live && evidenceOpen" :key="[plan.version, plan.verification, plan.scope.version].join('/')" :plan="plan" />
    <details v-if="plan.draft">
      <summary>{{ t('src.diff') }} · #{{ plan.draftBy }} · {{ plan.draftAt && adminTime(plan.draftAt, displayZone) }} {{ displayZone }}</summary>
      <Changes :before="plan.live?.settings" :after="plan.draft.settings" />
    </details>
    <div class="actions">
      <button class="primary" :disabled="!templates" @click="open('editDraft')">{{ t('src.editDraft') }}</button>
      <button v-if="plan.draft" @click="open('review')">{{ t('src.review') }}</button>
      <button v-if="plan.draft" @click="open('discard')">{{ t('src.discard') }}</button>
      <button v-if="plan.livePermission || plan.draftPermission" class="caution" @click="open('revoke')">{{ t('src.revoke') }}</button>
    </div>
    <button class="sample-toggle" :aria-expanded="sampleOpen" @click="sampleOpen = !sampleOpen">
      {{ t('src.samples') }} <span aria-hidden="true">{{ sampleOpen ? '−' : '+' }}</span>
    </button>
    <SamplePanel v-if="sampleOpen" :key="plan.version" :plan="plan" :online-allowed="!draftReason" />
    <p>{{ t('src.publishHint') }}</p>
    <div class="actions">
      <button v-if="plan.draft" :disabled="!canTest" @click="open('ONLINE_TEST')">{{ t('src.ONLINE_TEST') }}</button>
      <button v-if="plan.draft" :disabled="!canPublish" @click="open('publish')">{{ t('src.publish') }}</button>
      <button v-if="plan.live && !plan.enabled" :disabled="!canEnable" @click="open('enable')">{{ t('src.enable') }}</button>
      <button v-if="plan.enabled && paused" :disabled="!canEnable" @click="open('resume')">{{ t('src.resume') }}</button>
      <button v-if="plan.enabled" class="caution" @click="open('disable')">{{ t('src.disable') }}</button>
      <button v-if="plan.live" :disabled="!canCollect" @click="open('COLLECTION')">{{ t('src.COLLECTION') }}</button>
    </div>
    <Feedback :pending="loading" :error="dispatchError" :retry="() => refresh()" />
    <DispatchInfo v-if="dispatch" :status="dispatch" :now="now" />
    <DraftEditor v-if="modal === 'editDraft' && templates" :plan="editing" :scope-id="editing.scope.id"
      :templates="templates" :country="country" :directory="directory" @close="open(undefined)" @saved="saved" />
    <ReviewEditor v-else-if="modal === 'review'" :plan="editing" @close="open(undefined)" @saved="saved" />
    <Editor v-else-if="modal" :title="t('src.' + modal)" :action="t('src.' + modal)" :busy="busy"
      :error="error" @save="submit" @close="open(undefined)">
      <strong>{{ editing.sourceUrl }} · v{{ editing.version }}</strong>
      <p>{{ t('src.confirm.' + modal) }}</p>
      <p v-if="(modal === 'ONLINE_TEST' && dispatch?.state.onlineTestMode === 'CHROME') ||
          (modal === 'COLLECTION' && dispatch?.state.collectionMode === 'CHROME')">{{ t('src.chromeMode') }}</p>
      <p v-if="['ONLINE_TEST','publish','enable','resume','COLLECTION'].includes(modal)">
        {{ t('src.requestUrl') }} · {{ (modal === 'ONLINE_TEST' || modal === 'publish' ? editing.draft : editing.live)?.settings.requestUrl }}
      </p>
    </Editor>
  </div>
</template>
