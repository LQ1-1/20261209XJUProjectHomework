import type { Kind } from '../review/model.ts'

export const metrics = ['countries', 'brands', 'sources', 'exams'] as const
export type Metric = typeof metrics[number] | 'plans'
interface Run {
  id: number; planId: number; status: string; reason: string | null; httpStatus: number | null; createdAt: string
}
export interface Summary {
  asOf: string
  displayZone: string
  countries: number
  brands: number
  sources: number
  exams: number
  plans: { key: string; count: number }[]
  pending: { key: Kind; count: number }[]
  recent: Run[]
  exceptions: Run[]
}
export interface Item { id: number; label: string; state: string | null; nextRunAt: string | null }
export interface Page<T> { total: number; page: number; size: number; items: T[] }
export const categories = ['LOGIN', 'OPERATION', 'COLLECTION', 'SCHEDULE'] as const
export interface Event {
  id: number; category: string; action: string; status: string; actorId: number | null; targetId: number | null
  requestId: number | null; httpStatus: number | null; phase: string | null; reason: string | null
  affected: number | null; details: string | null; createdAt: string
}

export function filters(planId?: number) {
  return {
    category: planId ? 'COLLECTION' : '', action: planId ? 'COLLECTION' : '', status: '',
    actorId: '', targetId: planId ? String(planId) : '', from: '', until: '',
  }
}

export function clearedFilters(): ReturnType<typeof filters> {
  return { category: '', action: '', status: '', actorId: '', targetId: '', from: '', until: '' }
}

// The labels explicitly specify UTC, independent of the device time zone.
export function logQuery(values: ReturnType<typeof filters>) {
  const query = new URLSearchParams()
  for (const [key, raw] of Object.entries(values)) {
    const value = String(raw).trim()
    if (!value) continue
    if (key === 'from' || key === 'until') query.set(key, new Date(value + 'Z').toISOString())
    else query.set(key, value.toUpperCase())
  }
  return query.toString()
}

export const periods = ['publishedDays', 'rejectedDays', 'batchDays', 'collectionDays', 'scheduleDays', 'loginDays',
  'operationDays', 'applicationDays', 'errorDays', 'manualIntervalDays'] as const
export type Policy = Record<typeof periods[number], number> & {
  version: number; displayZone: string; scheduleZone: string
}
export interface Limit { planId: number; days: number | null; version: number }
export function validPolicy(p: Policy) {
  return periods.every(key => Number.isInteger(p[key]) && p[key] >= 1 && p[key] <= 36500)
    && p.batchDays >= Math.max(p.publishedDays, p.rejectedDays)
}
