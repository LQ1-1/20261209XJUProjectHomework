import type { Exam, Batch } from '../../public/exams/model.ts'
import { webLink } from '../../public/exams/model.ts'

export interface WindowInput extends Omit<Batch, 'matched' | 'inherited'> { inheritable: boolean }
export interface Input {
  typeId: number | null
  levelId: number | null
  countryId: number | null
  cityId: number | null
  centerId: number | null
  parentSessionId: number | null | ''
  examDateStart: string
  examDateEnd: string | null
  timezone: string | null
  status: Exam['status']
  published: boolean
  sourceUrls: string[]
  windows: WindowInput[]
  version?: number
}
export interface Correction {
  initial: Input
  fromBatch: boolean
  unknownCity: boolean
  submit: (input: Input) => Promise<void>
}
export interface Detail { id: number; data: Input; entryType: 'AUTOMATIC' | 'MANUAL'; updatedAt: string }
export interface Revision { version: number; actorId: number | null; createdAt: string; snapshot: string }
export interface Results {
  total: number
  items: { exam: Exam & { published: boolean }; archived: boolean }[]
}

export function emptyExam(): Input {
  return {
    typeId: null, levelId: null, countryId: null, cityId: null, centerId: null, parentSessionId: null,
    examDateStart: '', examDateEnd: null, timezone: null, status: 'SCHEDULED', published: false,
    sourceUrls: [''], windows: [],
  }
}

export function emptyWindow(): WindowInput {
  return {
    slotKey: '', label: '', openingMode: 'UNKNOWN', startDate: null, startTime: null,
    timezone: null, method: 'UNKNOWN', address: null, inheritable: false,
  }
}

export function payload(input: Input): Input {
  return {
    ...input, timezone: input.cityId ? null : input.timezone, parentSessionId: input.parentSessionId || null,
    examDateEnd: input.examDateEnd || null,
    windows: input.windows.map(w => ({
      ...w, startDate: w.openingMode === 'FIXED_DATE' ? w.startDate : null,
      startTime: w.openingMode === 'FIXED_DATE' && w.startTime ? w.startTime.slice(0, 5) : null,
      timezone: w.timezone || null, address: w.address || null,
    })),
  }
}

export function validate(input: Input, previous?: Input) {
  if (!input.typeId || !input.countryId || (!input.cityId && !input.timezone)) return 'invalid'
  if (input.sourceUrls.some(url => !webLink(url))) return 'invalidSource'
  if (previous && input.status !== 'RESCHEDULED' &&
    (previous.examDateStart !== input.examDateStart || previous.examDateEnd !== input.examDateEnd)) return 'reschedule'
  if (new Set(input.windows.map(w => w.slotKey)).size !== input.windows.length) return 'duplicateSlot'
  for (const w of input.windows) {
    if (w.startDate && w.startDate > (input.examDateEnd || input.examDateStart)) return 'late'
    if (w.address && w.method === 'ONLINE' && !webLink(w.address)) return 'invalidSource'
  }
  return ''
}
