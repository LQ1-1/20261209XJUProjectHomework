<script setup lang="ts">
import { CalendarDays, Clock } from '@lucide/vue'

defineOptions({ inheritAttrs: false })
defineProps<{ modelValue: string | null; time?: boolean }>()
defineEmits<{ 'update:modelValue': [value: string] }>()
</script>

<template>
  <span class="local-field">
    <input v-bind="$attrs" :type="time ? 'time' : 'date'" :value="modelValue"
      @input="$emit('update:modelValue', ($event.target as HTMLInputElement).value)">
    <span aria-hidden="true" :class="{ placeholder: !modelValue }">
      {{ time ? modelValue?.slice(0, 5) || 'HH:mm' : modelValue || 'YYYY-MM-DD' }}
      <component :is="time ? Clock : CalendarDays" :size="16" />
    </span>
  </span>
</template>

<style scoped>
.local-field { position: relative; min-width: 0; }
.local-field > span {
  position: absolute;
  inset: 1px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 10px;
  pointer-events: none;
  background: var(--field);
  font-size: 15px;
  font-weight: 400;
}
.local-field:focus-within > span { display: none; }
.placeholder { color: var(--muted); }
</style>
