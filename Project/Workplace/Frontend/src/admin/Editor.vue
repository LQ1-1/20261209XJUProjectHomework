<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { X } from '@lucide/vue'
import Feedback from './Feedback.vue'

defineProps<{ title: string; busy: boolean; error: string; action?: string; wide?: boolean }>()
defineEmits<{ close: []; save: [] }>()
const { t } = useI18n()
const dialog = ref<HTMLDialogElement>()
onMounted(() => dialog.value?.showModal())
</script>

<template>
  <dialog ref="dialog" :class="{ wide }" :aria-label="title" @cancel.prevent="!busy && $emit('close')">
    <form @submit.prevent="$emit('save')">
      <div class="row">
        <h2>{{ title }}</h2>
        <button type="button" :aria-label="t('close')" :disabled="busy" @click="$emit('close')"><X /></button>
      </div>
      <fieldset :disabled="busy" class="stack"><slot /></fieldset>
      <div class="commit">
        <Feedback :error="error" />
        <div class="actions">
          <button type="button" :disabled="busy" @click="$emit('close')">{{ t('admin.cancel') }}</button>
          <button class="primary" :disabled="busy">{{ action || t('admin.save') }}</button>
        </div>
      </div>
    </form>
  </dialog>
</template>
