<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Plus } from '@lucide/vue'
import { api, validPassword, type Account } from './session'
import { useAction, useRead } from '../requests'
import Feedback from '../Feedback.vue'
import Editor from '../Editor.vue'

const { t } = useI18n()
const { data, pending, error, reload } = useRead<Account[]>(() => 'accounts')
const save = useAction()
const target = ref<Account>()
const action = ref<'create' | 'resetPassword' | 'enable' | 'disable'>()
const username = ref('')
const password = ref('')
const done = ref(false)

function open(kind: typeof action.value, account?: Account) {
  target.value = account
  action.value = kind
  username.value = ''
  password.value = ''
  save.error.value = ''
  done.value = false
}
function submit() {
  const row = target.value
  if ((!row || action.value === 'resetPassword') && !validPassword(password.value)) {
    save.error.value = 'policy'
    return
  }
  save.run(async () => {
    if (!row) await api('accounts', 'POST', { username: username.value, password: password.value })
    else if (action.value === 'resetPassword') {
      await api('accounts/' + row.id + '/reset', 'POST', { version: row.version, temporaryPassword: password.value })
    } else await api('accounts/' + row.id, 'PATCH', { version: row.version, enabled: !row.enabled })
    open(undefined)
    done.value = true
    reload()
  })
}
</script>

<template>
  <div class="section-head">
    <h2>{{ t('admin.accounts') }}</h2>
    <button class="primary" @click="open('create')"><Plus :size="17" />{{ t('admin.create') }}</button>
  </div>
  <Feedback :error="error" :pending="pending" :retry="reload" />
  <p role="status" v-if="done">{{ t('admin.saved') }}</p>
  <div v-for="row in data" :key="row.id" class="record">
    <div><strong>{{ row.username }}</strong><p>{{ t('admin.' + row.role) }}
      · {{ t(row.enabled ? 'admin.enabled' : 'admin.disabled') }}
      <template v-if="row.mustChangePassword"> · {{ t('admin.temporary') }}</template>
    </p></div>
    <div v-if="row.role === 'ADMIN'" class="actions">
      <button @click="open('resetPassword', row)">{{ t('admin.resetPassword') }}</button>
      <button @click="open(row.enabled ? 'disable' : 'enable', row)">{{ t(row.enabled ? 'admin.disable' : 'admin.enable') }}</button>
    </div>
  </div>
  <Editor v-if="action" :title="t('admin.' + action)" :action="t('admin.' + action)"
    :busy="save.busy.value" :error="save.error.value" @close="open(undefined)" @save="submit">
    <strong v-if="target">{{ target.username }}</strong>
    <label v-else>{{ t('admin.username') }}
      <input v-model.trim="username" required maxlength="64" pattern="[a-zA-Z0-9._\-]{1,64}" autocomplete="off">
    </label>
    <template v-if="action === 'create' || action === 'resetPassword'">
      <label>{{ t('admin.temporary') }}<input type="password" v-model="password" autocomplete="new-password" required></label>
      <p>{{ t('admin.policy') }} {{ t('admin.required') }}</p>
    </template>
    <p v-if="action === 'disable' || action === 'resetPassword'">{{ t('admin.revoke') }}</p>
  </Editor>
</template>
