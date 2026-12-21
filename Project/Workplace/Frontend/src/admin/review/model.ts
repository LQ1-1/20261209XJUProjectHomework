import { emptyExam, type Detail, type Input, type WindowInput } from '../exams/model.ts'

export const kinds = ['FIRST_BATCH', 'BULK_MISSING', 'ANOMALY', 'CONFLICT', 'MISSING', 'MANUAL_CHECK'] as const
export const states = ['PENDING', 'COMPLETED', 'CANCELLED'] as const
export type Kind = typeof kinds[number]
export type Action = 'APPROVE' | 'REJECT' | 'DEFER' | 'CORRECT'
export interface Task {
  id: number
  kind: Kind
  status: typeof states[number]
  summary?: string | null
  reason: string
  version: number
  businessVersion: number
  batchId: number | null
  sessionId: number | null
  stagingId: number | null
  updatedAt: string
  resolvedBy: number | null
  resolvedAt: string | null
  result: string | null
}
export interface Row {
  id: number
  valid: boolean
  data: {
    examName: string
    levelId: number | null
    levelName: string | null
    cityId: number | null
    cityName: string | null
    centerId: number | null
    centerName: string | null
    examDateStart: string | null
    examDateEnd: string | null
    status: Input['status']
    windows: WindowInput[]
    issues: string[]
  }
}
export interface Preview {
  task: Task
  batch: {
    id: number; planId: number; typeId: number; countryId: number; url: string; observedAt: string
    total: number; valid: number; removedRows: number; version: number
  } | null
  current: Detail | null
  rows: Row[]
  missingSessionIds: number[]
  detailsExpired: boolean
}
export function needsZone(preview: Preview) {
  return preview.task.kind === 'FIRST_BATCH' && preview.rows.some(row => row.valid && row.data.cityId == null)
}

export function actions({ task, rows, current }: Preview): Action[] {
  if (task.status !== 'PENDING') return []
  switch (task.kind) {
    case 'MANUAL_CHECK': return ['APPROVE', 'CORRECT', 'DEFER']
    case 'ANOMALY': return ['CORRECT', 'REJECT']
    case 'CONFLICT': {
      const row = rows.find(row => row.id === task.stagingId)
      const old = current?.data
      if (row?.valid && old?.published && old.status === 'SCHEDULED' &&
          ['MANUAL_RECORD', 'REGISTRATION_CONFLICT'].includes(task.reason)) {
        const combined = new Map([...old.windows, ...row.data.windows].map(w => [w.slotKey, w]))
        if (combined.size <= 100 && ![...combined.values()].some(w => w.inheritable)) return ['APPROVE', 'CORRECT', 'REJECT']
      }
      return ['CORRECT', 'REJECT']
    }
    default: return ['APPROVE', 'REJECT']
  }
}

export function decision(task: Task, action: Action, archiveTimezone?: string, correction?: Input, targetSessionId?: number) {
  const result = { version: task.version, businessVersion: task.businessVersion, action }
  if (action === 'CORRECT') return { ...result, correction, ...(targetSessionId ? { targetSessionId } : {}) }
  if (action === 'APPROVE' && task.kind === 'FIRST_BATCH' && archiveTimezone) return { ...result, archiveTimezone }
  return result
}

// For an existing session keep all current windows until the reviewer explicitly edits them.
export function correctionDraft(preview: Preview, target?: Detail): Input {
  const { batch, current, rows } = preview
  const prior = target ?? current
  if (!batch && prior) return structuredClone(prior.data)
  if (!batch) throw new Error('Missing batch')
  const candidate = rows[0]?.data
  const input = prior ? structuredClone(prior.data) : emptyExam()
  if (!prior && candidate) {
    input.cityId = candidate.cityId
    input.centerId = candidate.centerId
    input.levelId = candidate.levelId
    input.examDateStart = candidate.examDateStart ?? ''
    input.examDateEnd = candidate.examDateEnd
    input.windows = candidate.windows.map(w => ({ ...w, slotKey: w.slotKey ?? '', label: w.label ?? '' }))
  }
  if (target) {
    input.status = 'RESCHEDULED'
    input.examDateStart = candidate?.examDateStart ?? ''
    input.examDateEnd = candidate?.examDateEnd ?? null
  }
  return {
    ...input, typeId: batch.typeId, countryId: batch.countryId, sourceUrls: [batch.url], published: true,
    windows: input.windows.map(w => ({ ...w, inheritable: false })),
  }
}
