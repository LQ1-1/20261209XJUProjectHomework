<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { reasonInfo } from './reasons'

const props = defineProps<{ code?: string | null }>()
const { t } = useI18n()
const info = computed(() => reasonInfo(props.code))
</script>

<template>
  <template v-if="info">{{ t(info.key, info.params ?? {}) }}</template>
</template>
