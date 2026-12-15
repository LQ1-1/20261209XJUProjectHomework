<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { CalendarDays, Database, Languages, MapPin, Users, KeyRound, LogOut, ArrowLeft } from '@lucide/vue'
import Toolbar from '../shared/Toolbar.vue'
import { user, restore, logout } from './access/session'
import { useAction } from './requests'
import Accounts from './access/Accounts.vue'
import Credentials from './access/Credentials.vue'
import Feedback from './Feedback.vue'
import Dictionary from './catalog/Dictionary.vue'
import Sources from './sources/Sources.vue'
import Exams from './exams/Exams.vue'
import './admin.css'

const { t } = useI18n()
const { busy, error, run } = useAction()
const icons = { exams: CalendarDays, geography: MapPin, catalog: Languages, sources: Database, accounts: Users, passwordChange: KeyRound }
type Section = keyof typeof icons
const section = ref<Section>('exams')
const sections = computed(() => (Object.keys(icons) as Section[]).filter(key =>
  key !== 'accounts' || user.value?.role === 'SUPER_ADMIN'))
const zones = Intl.supportedValuesOf('timeZone')
watch(user, () => { section.value = 'exams' })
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
        <button v-for="key in sections" :key="key" :aria-pressed="section === key" @click="section = key">
          <component :is="icons[key]" :size="18" />{{ t('admin.' + key) }}
        </button>
      </nav>
      <section class="content">
        <Exams v-if="section === 'exams'" />
        <Dictionary v-else-if="section === 'geography' || section === 'catalog'" :key="section" :geography="section === 'geography'" />
        <Sources v-else-if="section === 'sources'" />
        <Accounts v-else-if="section === 'accounts' && user.role === 'SUPER_ADMIN'" />
        <Credentials v-else-if="section === 'passwordChange'" />
      </section>
    </div>
    <datalist id="zones"><option v-for="zone in zones" :key="zone">{{ zone }}</option></datalist>
  </main>
</template>
