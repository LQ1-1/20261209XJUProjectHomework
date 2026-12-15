<script setup lang="ts">
import { useI18n } from 'vue-i18n'
defineProps<{ error?: string; pending?: boolean; retry?: () => void }>()
const { t } = useI18n()
</script>

<template>
  <p v-if="error" role="alert">{{ t('admin.' + error) }}
    <button v-if="retry" type="button" @click="retry">{{ t('retry') }}</button>
  </p>
  <p v-else-if="pending" role="status">{{ t('admin.loading') }}</p>
</template>
