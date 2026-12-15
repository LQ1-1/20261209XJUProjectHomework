<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ArrowRight } from '@lucide/vue'
import { changePassword, login, notice, user, validPassword } from './session'
import { useAction } from '../requests'
import Feedback from '../Feedback.vue'

const { t } = useI18n()
const username = ref('')
const password = ref('')
const replacement = ref('')
const confirm = ref('')
const { busy, error, run } = useAction()

function submit() {
  notice.value = ''
  if (user.value && !validPassword(replacement.value)) error.value = 'policy'
  else if (user.value && replacement.value !== confirm.value) error.value = 'mismatch'
  else run(async () => {
    if (user.value) await changePassword(password.value, replacement.value)
    else await login(username.value, password.value)
    password.value = replacement.value = confirm.value = ''
  })
}
</script>

<template>
  <form class="auth-box stack" @submit.prevent="submit">
    <h2>{{ t(user ? 'admin.passwordChange' : 'admin.login') }}</h2>
    <p v-if="user?.mustChangePassword">{{ t('admin.required') }}</p>
    <p v-if="notice" role="status">{{ t('admin.' + notice) }}</p>
    <label v-if="!user">{{ t('admin.username') }}
      <input v-model.trim="username" autocomplete="username" required maxlength="64">
    </label>
    <label>{{ t(user ? 'admin.old' : 'admin.password') }}
      <input type="password" v-model="password" autocomplete="current-password" required>
    </label>
    <template v-if="user">
      <label>{{ t('admin.new') }}<input v-model="replacement" type="password" autocomplete="new-password" required></label>
      <label>{{ t('admin.confirm') }}<input v-model="confirm" type="password" autocomplete="new-password" required></label>
      <p>{{ t('admin.policy') }}</p>
    </template>
    <Feedback :error="error === 'invalid' ? 'changeFailed' : error" />
    <button class="primary" :disabled="busy">{{ t(user ? 'admin.save' : 'admin.login') }}<ArrowRight :size="18" /></button>
  </form>
</template>
