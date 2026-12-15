<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { ChevronLeft, ChevronRight } from '@lucide/vue'
defineProps<{ total?: number; next?: boolean }>()
const page = defineModel<number>({ required: true })
const { t } = useI18n()
</script>

<template>
  <div v-if="page > 1 || next || (total ?? 0) > 20" class="row pager">
    <button :disabled="page === 1" @click="page--"><ChevronLeft :size="16" />{{ t('previous') }}</button>
    <span>{{ t('pageNumber', { n: page }) }}<template v-if="total"> / {{ Math.ceil(total / 20) }}</template></span>
    <button :disabled="total == null ? !next : page * 20 >= total" @click="page++">{{ t('next') }}<ChevronRight :size="16" /></button>
  </div>
</template>
