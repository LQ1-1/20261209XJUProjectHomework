<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { useRead } from '../requests'
import { useDisplayZone } from '../time'
import { adminTime } from '../../shared/dates'
import Feedback from '../Feedback.vue'
import type { Evidence, Plan } from './model'

const props = defineProps<{ plan: Plan }>()
const { t } = useI18n()
const { zone } = useDisplayZone()
const { data, pending, error, reload } = useRead<Evidence>(() =>
  'sources/' + props.plan.id + '/evidence?version=' + props.plan.version)
</script>

<template>
  <section class="snapshot">
    <Feedback :pending="pending" :error="error" :retry="reload" />
    <template v-if="data">
      <div class="row">
        <h3>{{ t('src.live') }} · {{ adminTime(data.checkedAt, zone) }} {{ zone }}</h3>
        <button @click="reload">{{ t('src.recheck') }}</button>
      </div>
      <p>SHA-256 · {{ data.configHash }}</p>
      <p v-if="data.access">
        {{ t('src.ONLINE_TEST') }} #{{ data.access.taskId }} · {{ t('src.request') }} #{{ data.access.requestId }}
        · HTTP {{ data.access.httpStatus }} · {{ t('src.permission') }} #{{ data.access.permissionId }}
        · {{ adminTime(data.access.finishedAt, zone) }} {{ zone }}
      </p>
      <p v-else>{{ t('src.noTrace') }}</p>
      <p v-if="data.verification">{{ t('src.' + data.verification) }}</p>
      <template v-if="data.firstReview">
        <p>{{ t('ops.FIRST_BATCH') }} #{{ data.firstReview.taskId }} · {{ t('ops.batch') }} #{{ data.firstReview.batchId }}
          · {{ t('ops.' + data.firstReview.status) }}
          <span v-if="data.firstReview.resolvedAt">
            · {{ data.firstReview.result === 'APPROVE' || data.firstReview.result === 'REJECT'
              ? t('ops.' + data.firstReview.result) : data.firstReview.result }}
            <span v-if="data.firstReview.resolvedBy"> · #{{ data.firstReview.resolvedBy }}</span>
            · {{ adminTime(data.firstReview.resolvedAt, zone) }} {{ zone }}
          </span>
        </p>
        <p v-if="data.firstReview.validRows != null">
          {{ t('src.firstCounts', { valid: data.firstReview.validRows, issues: data.firstReview.issueRows }) }}
        </p>
      </template>
      <p><strong>{{ t('src.publicCount', { n: data.examples[0]?.total ?? 0 }) }}</strong></p>
      <p v-for="exam in data.examples" :key="exam.sessionId">#{{ exam.sessionId }} · {{ exam.examDate }}</p>
      <p>{{ t('src.publicHint') }}</p>
      <a :href="'/?countryIds=' + data.countryId + '&typeIds=' + data.typeId" target="_blank" rel="noopener noreferrer">
        {{ t('src.openPublic') }} ↗
      </a>
    </template>
  </section>
</template>
