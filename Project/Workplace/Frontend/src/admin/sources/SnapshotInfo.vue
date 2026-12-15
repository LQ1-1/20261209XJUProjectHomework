<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { useDisplayZone } from '../time'
import { adminTime } from '../../shared/dates'
import { rights, testStatus, type Snapshot, type Permission } from './model'

defineProps<{ config: Snapshot | null; grant: Permission | null; reason: string; label: string }>()
const { t } = useI18n()
const { zone: displayZone } = useDisplayZone()
</script>

<template>
  <section class="snapshot">
    <h3>{{ label }}</h3>
    <p v-if="!config">{{ t('src.noConfig') }}</p>
    <template v-else>
      <strong>{{ config.input.name }}</strong>
      <p>{{ config.settings.requestUrl }}</p>
      <p v-if="config.input.templateId">{{ config.input.templateId }} · v{{ config.input.templateVersion }}</p>
      <p v-if="config.input.remarks">{{ config.input.remarks }}</p>
      <p :class="{ caution: reason }">{{ t('src.' + (reason || 'permitted')) }}</p>
      <p>{{ t('src.ONLINE_TEST') }} · {{ t('src.' + testStatus(config)) }}</p>
      <p v-if="config.onlineTest">{{ adminTime(config.onlineTest.testedAt, displayZone) }} {{ displayZone }}</p>
      <details v-if="grant">
        <summary>{{ t('src.permission') }} #{{ grant.id }}</summary>
        <p v-for="key in rights" :key="key">{{ t('src.' + key) }} · {{ t(grant[key] ? 'src.yes' : 'src.no') }}</p>
        <p>{{ t('src.evidence') }} · {{ grant.evidence }}</p>
        <p>{{ t('src.restrictions') }} · {{ grant.restrictions }}</p>
        <p>{{ t('src.minimum') }} · {{ grant.minimumDays }}</p>
        <p>{{ t('src.review') }} · #{{ grant.reviewedBy }} · {{ adminTime(grant.reviewedAt, 'UTC') }} UTC</p>
        <p v-if="grant.expiresAt">{{ t('src.expires') }} · {{ adminTime(grant.expiresAt, 'UTC') }}</p>
        <p v-if="grant.revokedAt">{{ t('src.revoked') }} · {{ adminTime(grant.revokedAt, 'UTC') }} UTC</p>
      </details>
      <details>
        <summary>{{ t('src.rules') }}</summary>
        <pre>{{ JSON.stringify(config.settings, null, 2) }}</pre>
        <p>SHA-256 · {{ config.hash }}</p>
      </details>
    </template>
  </section>
</template>
