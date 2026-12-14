import type { statuses } from '../filters/query.ts'

export interface Exam {
  id: number
  examName: string
  level: string | null
  country: string
  countryId: number
  cityId: number | null
  city: string | null
  center: string | null
  examDateStart: string
  examDateEnd: string | null
  originalStart: string | null
  originalEnd: string | null
  earliest: string | null
  status: typeof statuses[number]
}

export interface Batch {
  slotKey: string
  label: string
  openingMode: 'FIXED_DATE' | 'NOT_ANNOUNCED' | 'ROLLING' | 'ALREADY_OPEN' | 'CONTACT_CENTER' | 'UNKNOWN'
  startDate: string | null
  startTime: string | null
  timezone: string | null
  method: 'ONLINE' | 'EMAIL' | 'PHONE' | 'IN_PERSON' | 'POSTAL' | 'OTHER' | 'UNKNOWN'
  address: string | null
  inherited: boolean
  matched: boolean
}

interface Source {
  url: string
  lastVerifiedAt: string
  stale: boolean
}

export interface SessionCard {
  exam: Exam
  archived: boolean
  freshness: 'FRESH' | 'STALE' | 'ARCHIVED' | 'PENDING_REVIEW'
  windows: Batch[]
  sources: Source[]
}

export function sourceState(card: Pick<SessionCard, 'freshness' | 'sources' | 'archived'>) {
  if (card.archived || card.freshness === 'ARCHIVED') return 'archived'
  if (card.freshness === 'PENDING_REVIEW') return 'pending'
  if (!card.sources.length) return 'noSources'
  const stale = card.sources.filter(s => s.stale).length
  if (stale && stale < card.sources.length) return 'partlyStale'
  return stale || card.freshness === 'STALE' ? 'stale' : 'fresh'
}

export function webLink(value: string): URL | null {
  if (!/^https?:\/\/[^/]/i.test(value) || /[\s\\]/.test(value)) return null
  try {
    const url = new URL(value)
    return url.username || url.password ? null : url
  } catch {
    return null
  }
}

// Only explicit registration channels can produce actions. Never use a source as a fallback.
export function registrationLink(method: Batch['method'], address: string | null) {
  if (!address) return null
  if (method === 'ONLINE') return webLink(address)?.href ?? null
  if (method === 'EMAIL' && /^[a-z0-9._+-]+@[a-z0-9.-]+\.[a-z]{2,}$/i.test(address)) {
    return 'mailto:' + address
  }
  if (method === 'PHONE' && /^[+()0-9 .-]{3,64}$/.test(address)) {
    const number = address.replace(/[() .-]/g, '')
    if (/^\+?\d{3,}$/.test(number)) return 'tel:' + number
  }
  return null
}
