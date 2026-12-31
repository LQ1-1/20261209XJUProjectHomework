import { emptyExam } from '../src/admin/exams/model.ts'
import type { Preview, Kind } from '../src/admin/review/model.ts'
import type { Policy } from '../src/admin/operations/model.ts'

export const now = '2026-12-15T06:07:08Z'
export const policy: Policy = {
  publishedDays: 15, rejectedDays: 30, batchDays: 60, collectionDays: 30, scheduleDays: 60, loginDays: 60,
  operationDays: 180, applicationDays: 14, errorDays: 90, manualIntervalDays: 30, version: 4,
  scheduleZone: 'Asia/Shanghai', displayZone: 'Europe/Berlin',
}
export const existing = {
  id: 12, entryType: 'MANUAL' as const, updatedAt: now, data: {
    ...emptyExam(), version: 3, typeId: 1, countryId: 5, published: true,
    sourceUrls: ['https://example.invalid/old'], examDateStart: '2027-02-15', timezone: 'Europe/Berlin',
  },
}
export function preview(kind: Kind): Preview {
  const current = ['MANUAL_CHECK', 'CONFLICT', 'MISSING'].includes(kind) ? structuredClone(existing) : null
  const batch = kind === 'MANUAL_CHECK' ? null : {
    id: 42, planId: 9, typeId: 1, countryId: 5, url: 'https://example.invalid/new',
    total: 1, valid: 1, removedRows: 0, observedAt: now, version: 7,
  }
  return {
    task: {
      id: 33, version: 2, businessVersion: current?.data.version ?? 7, status: 'PENDING', kind,
      sessionId: current?.id ?? null, stagingId: batch ? 55 : null, batchId: batch?.id ?? null,
      reason: 'MANUAL_RECORD', updatedAt: now, resolvedBy: null, resolvedAt: null, result: null,
      summary: 'Example Test · DE · 2027-04-05',
    },
    batch, current, detailsExpired: false, missingSessionIds: [],
    rows: batch ? [{ id: 55, valid: kind !== 'ANOMALY', data: {
      examName: 'Example Test', levelId: null, levelName: null, cityName: null, cityId: null, centerId: null,
      centerName: null, examDateStart: '2027-04-05', examDateEnd: null, status: 'SCHEDULED', issues: [], windows: [],
    } }] : [],
  }
}
