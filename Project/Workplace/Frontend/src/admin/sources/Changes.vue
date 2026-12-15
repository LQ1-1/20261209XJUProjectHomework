<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { differences, type Settings } from './model'
const props = defineProps<{ before?: Settings; after?: Settings }>()
const changes = computed(() => differences(props.before, props.after))
const { t } = useI18n()
</script>

<template>
  <p v-if="!changes.length">{{ t('src.same') }}</p>
  <div v-for="row in changes" :key="row.key" class="diff">
    <code>{{ row.key }}</code><span>{{ row.before || '—' }}</span><b>→</b><strong>{{ row.after || '—' }}</strong>
  </div>
</template>
