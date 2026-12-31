import type { Exam } from '../../public/exams/model'
import type { WindowInput } from '../exams/model'
import type { Preview } from './model'

// Every field shown here has a readable "before → after" value in the detail panel.
export type FieldDiff =
  | { field: 'examDateStart' | 'examDateEnd'; before: string | null; after: string | null }
  | { field: 'status'; before: Exam['status']; after: Exam['status'] }
  | { field: 'level' | 'city' | 'center'; before: number | null; after: number | null }
  | { field: 'source'; before: string; after: string }

export interface WindowDiff {
  slotKey: string
  change: 'added' | 'removed' | 'changed'
  before?: WindowInput
  after?: WindowInput
}

export interface ReviewDifferences {
  incomingCount: number
  newSession: boolean
  fields: FieldDiff[]
  windows: WindowDiff[]
}

function signature(window: WindowInput) {
  return JSON.stringify([
    window.label, window.openingMode, window.startDate, window.startTime,
    window.timezone, window.method, window.address, window.inheritable,
  ])
}

// Compare the first incoming record with the current session so reviewers see
// what needs a decision before reading complete raw rows and source evidence.
// Batch-level tasks (first batch, bulk disappearance) are judged by their row list.
export function reviewDifferences(preview: Pick<Preview, 'task' | 'current' | 'rows' | 'batch'>): ReviewDifferences | null {
  if (!['ANOMALY', 'CONFLICT', 'MANUAL_CHECK'].includes(preview.task.kind)) return null
  const row = preview.rows[0]
  if (!row) return null
  const incomingCount = preview.rows.length
  const current = preview.current
  if (!current) return { incomingCount, newSession: true, fields: [], windows: [] }
  const before = current.data
  const after = row.data
  const fields: FieldDiff[] = []
  if (before.examDateStart !== (after.examDateStart ?? null))
    fields.push({ field: 'examDateStart', before: before.examDateStart || null, after: after.examDateStart ?? null })
  if ((before.examDateEnd ?? null) !== (after.examDateEnd ?? null))
    fields.push({ field: 'examDateEnd', before: before.examDateEnd ?? null, after: after.examDateEnd ?? null })
  if (before.status !== after.status)
    fields.push({ field: 'status', before: before.status, after: after.status })
  if ((before.levelId ?? null) !== (after.levelId ?? null))
    fields.push({ field: 'level', before: before.levelId ?? null, after: after.levelId ?? null })
  if ((before.cityId ?? null) !== (after.cityId ?? null))
    fields.push({ field: 'city', before: before.cityId ?? null, after: after.cityId ?? null })
  if ((before.centerId ?? null) !== (after.centerId ?? null))
    fields.push({ field: 'center', before: before.centerId ?? null, after: after.centerId ?? null })
  if (preview.batch?.url && !before.sourceUrls.includes(preview.batch.url))
    fields.push({ field: 'source', before: before.sourceUrls.join(' / '), after: preview.batch.url })
  const oldWindows = new Map(before.windows.map(window => [window.slotKey, window]))
  const newWindows = new Map(after.windows.map(window => [window.slotKey, window]))
  const windows: WindowDiff[] = []
  for (const [slotKey, window] of newWindows) {
    const old = oldWindows.get(slotKey)
    if (!old) windows.push({ slotKey, change: 'added', after: window })
    else if (signature(old) !== signature(window)) windows.push({ slotKey, change: 'changed', before: old, after: window })
  }
  for (const [slotKey, window] of oldWindows) {
    if (!newWindows.has(slotKey)) windows.push({ slotKey, change: 'removed', before: window })
  }
  return { incomingCount, newSession: false, fields, windows }
}
