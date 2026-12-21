<script setup lang="ts">
import { computed, ref, watch, provide } from 'vue'
import { useI18n } from 'vue-i18n'
import { LayoutDashboard, ChevronDown, BookOpen, ShieldAlert, ListChecks, ScrollText, Settings, CalendarDays, Database, Languages, MapPin, Users, KeyRound, LogOut, ArrowLeft } from '@lucide/vue'
import { displayZoneKey, supportedZone } from './time'
import Toolbar from '../shared/Toolbar.vue'
import { user, restore, logout } from './access/session'
import { useAction, useRead } from './requests'
import Accounts from './access/Accounts.vue'
import Credentials from './access/Credentials.vue'
import Feedback from './Feedback.vue'
import Dictionary from './catalog/Dictionary.vue'
import Sources from './sources/Sources.vue'
import Exams from './exams/Exams.vue'
import Dashboard from './operations/Dashboard.vue'
import Logs from './operations/Logs.vue'
import MissingPolicy from './operations/MissingPolicy.vue'
import Retention from './operations/Retention.vue'
import Reviews from './review/Reviews.vue'
import type { Summary } from './operations/model'
import type { Kind } from './review/model'
import './admin.css'
import './operations/operations.css'

const { t } = useI18n()
const { busy, error, run } = useAction()
const icons = {
  dashboard: LayoutDashboard, exams: CalendarDays, geography: MapPin, catalog: Languages, sources: Database,
  reviews: ListChecks, logs: ScrollText, retention: Settings, missingPolicy: ShieldAlert, accounts: Users, passwordChange: KeyRound,
}
type Section = keyof typeof icons
const section = ref<Section>('exams')
const primary: Section[] = ['exams', 'reviews', 'sources', 'dashboard']
const groups = computed(() => [
  { key: 'referenceData', icon: BookOpen, items: ['catalog', 'geography'] as Section[] },
  { key: 'systemSettings', icon: Settings, items: (user.value?.role === 'SUPER_ADMIN'
    ? ['logs', 'missingPolicy', 'retention', 'accounts', 'passwordChange']
    : ['logs', 'passwordChange']) as Section[] },
])
const expanded = ref<string>()
const zones = Intl.supportedValuesOf('timeZone')
const kind = ref<Kind>()
const logPlan = ref<number>()
const zone = ref('Asia/Shanghai')
provide(displayZoneKey, zone)
const dashboard = useRead<Summary>(() => user.value && !user.value.mustChangePassword ? 'dashboard' : undefined)
watch(dashboard.data, value => { if (value?.displayZone) zone.value = supportedZone(value.displayZone) })
function navigate(key: Section, filter?: { kind?: Kind; plan?: number }) {
  if (key === 'dashboard') dashboard.reload()
  kind.value = filter?.kind
  logPlan.value = filter?.plan
  expanded.value = groups.value.find(group => group.items.includes(key))?.key
  section.value = key
}
watch(user, () => { zone.value = 'Asia/Shanghai'; navigate('exams') })
function init() { run(restore) }
init()
window.addEventListener('pageshow', event => { if (event.persisted) location.reload() })
</script>

<template>
  <Toolbar admin>
    <a class="help" href="/" :aria-label="t('title')"><ArrowLeft :size="19" /><span>{{ t('title') }}</span></a>
  </Toolbar>
  <main class="admin wrap">
    <div class="admin-heading">
      <h1>{{ t('admin.title') }}</h1>
      <div v-if="user" class="actions">
        <strong>{{ user.username }} · {{ t('admin.' + user.role) }}</strong>
        <button :disabled="busy" @click="run(logout)"><LogOut :size="16" />{{ t('admin.logout') }}</button>
      </div>
    </div>
    <Feedback :error="error" :pending="busy" :retry="!user ? init : undefined" />
    <Credentials v-if="!user && !busy && !error" />
    <Credentials v-else-if="user?.mustChangePassword" />
    <div v-else-if="user" class="admin-grid">
      <nav :aria-label="t('admin.title')">
        <button v-for="key in primary" :key="key" :aria-pressed="section === key" @click="navigate(key)">
          <component :is="icons[key]" :size="18" />{{ t('admin.' + key) }}
        </button>
        <div v-for="group in groups" :key="group.key" class="nav-group">
          <button :aria-expanded="expanded === group.key" :aria-controls="group.key"
            :class="{ current: group.items.includes(section) }"
            @click="expanded = expanded === group.key ? undefined : group.key">
            <component :is="group.icon" :size="18" />{{ t('admin.' + group.key) }}
            <ChevronDown class="chevron" :size="16" />
          </button>
          <div v-show="expanded === group.key" :id="group.key">
            <button v-for="key in group.items" :key="key" :aria-pressed="section === key" @click="navigate(key)">
              <component :is="icons[key]" :size="16" />{{ t('admin.' + key) }}
            </button>
          </div>
        </div>
      </nav>
      <section class="content">
        <template v-if="section === 'dashboard'">
          <Feedback :error="dashboard.error.value" :pending="dashboard.pending.value" :retry="dashboard.reload" />
          <Dashboard v-if="dashboard.data.value" :summary="dashboard.data.value" :zone="zone" @refresh="dashboard.reload"
            @reviews="navigate('reviews', { kind: $event })" @logs="navigate('logs', { plan: $event })" />
        </template>
        <Reviews v-else-if="section === 'reviews'" :key="kind" :initial="kind" :zone="zone" />
        <Logs v-else-if="section === 'logs'" :key="logPlan" :plan="logPlan" :zone="zone" />
        <MissingPolicy v-else-if="section === 'missingPolicy' && user.role === 'SUPER_ADMIN'" />
        <Retention v-else-if="section === 'retention' && user.role === 'SUPER_ADMIN'" @zone="zone = supportedZone($event)" />
        <Exams v-else-if="section === 'exams'" />
        <Dictionary v-else-if="section === 'geography' || section === 'catalog'" :key="section" :geography="section === 'geography'" />
        <Sources v-else-if="section === 'sources'" />
        <Accounts v-else-if="section === 'accounts' && user.role === 'SUPER_ADMIN'" />
        <Credentials v-else-if="section === 'passwordChange'" />
      </section>
    </div>
    <datalist id="zones"><option v-for="zone in zones" :key="zone">{{ zone }}</option></datalist>
  </main>
</template>
