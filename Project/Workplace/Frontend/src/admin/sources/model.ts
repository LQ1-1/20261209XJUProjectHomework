import { webLink } from '../../public/exams/model.ts'

export interface Scope {
  id: number
  countryId: number
  typeId: number
  intervalDays: number
  enabled: boolean
  version: number
}
export interface Settings {
  requestUrl: string
  countryFilter: string
  format: 'HTML' | 'JSON' | 'ADAPTER'
  rules: Record<string, string>
  datePattern: string
  timezone: string | null
}
export interface Template { id: string; version: number; defaults: Settings }
export interface Draft {
  name: string
  remarks: string | null
  templateId: string | null
  templateVersion: number | null
  custom: Partial<Settings> | null
}
export interface Snapshot {
  input: Draft
  settings: Settings
  targetHash: string
  hash: string
  permissionId: number | null
  onlineTest: { hash: string; testedAt: string; outcome: 'RECORDS' | 'CONFIRMED_EMPTY' | 'FAILED' } | null
}
export const rights = ['access', 'extract', 'storage', 'display'] as const
export interface Permission {
  id: number
  targetHash: string
  access: boolean
  extract: boolean
  storage: boolean
  display: boolean
  evidence: string
  restrictions: string
  minimumDays: number
  expiresAt: string | null
  reviewedAt: string
  reviewedBy: number
  revokedAt: string | null
}
export interface Plan {
  id: number
  sourceUrl: string
  scope: Scope
  enabled: boolean
  live: Snapshot | null
  draft: Snapshot | null
  draftBy: number | null
  draftAt: string | null
  livePermission: Permission | null
  draftPermission: Permission | null
  verification: 'PENDING_FIRST_RECORD' | 'PENDING_REVIEW' | 'APPROVED' | null
  availableTemplate: Template | null
  ignoredVersion: number | null
  version: number
}
export interface Access {
  lastAttemptAt: string | null
  lastSuccessAt: string | null
  nextAllowedAt: string | null
  lastHttpStatus: number | null
}
export type Purpose = 'ONLINE_TEST' | 'COLLECTION'
export interface Task {
  id: number
  requestId: number | null
  purpose: Purpose
  status: string
  phase: string | null
  reason: string | null
  scheduledAt: string
  finishedAt: string | null
}
export interface Dispatch {
  processorReady: boolean
  state: {
    schedule: { nextRunAt: string | null; lastSuccessAt: string | null; consecutiveFailures: number; pausedReason: string | null } | null
    collection: Access | null
    onlineTest: Access | null
    recent: Task[]
    onlineTestMode?: 'CHROME' | null
    collectionMode?: 'CHROME' | null
  }
}

export function testStatus(config: Snapshot | null) {
  const test = config?.onlineTest
  return test && test.hash === config?.hash ? test.outcome : 'untested'
}

// Mirrors the checks useful to an editor. The server revalidates every action in its transaction.
export function blocked(scope: Scope, config: Snapshot | null, grant: Permission | null, now: number) {
  if (!config) return 'noConfig'
  if (!scope.enabled) return 'scopeOff'
  if (!grant || grant.id !== config.permissionId || grant.targetHash !== config.targetHash) return 'unreviewed'
  if (grant.revokedAt || !rights.every(key => grant[key])) return 'noPermission'
  if (grant.expiresAt && Date.parse(grant.expiresAt) <= now) return 'expiredGrant'
  if (scope.intervalDays < grant.minimumDays) return 'tooFrequent'
  return ''
}

export function verified(config: Snapshot | null) {
  return ['RECORDS', 'CONFIRMED_EMPTY'].includes(testStatus(config))
}

export function remaining(access: Access | null, now: number) {
  if (!access?.nextAllowedAt) return ''
  const seconds = Math.ceil((Date.parse(access.nextAllowedAt) - now) / 1000)
  if (!(seconds > 0)) return ''
  return [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60]
    .map(n => String(n).padStart(2, '0')).join(':')
}

export function validUrl(value: string) {
  return !value.includes('#') && !!webLink(value)
}

export const fields = ['requestUrl', 'countryFilter', 'format', 'datePattern', 'timezone'] as const
export const requiredRules = ['rows', 'country', 'examName', 'date']
export const ruleKeys = [...requiredRules, 'total', 'complete', 'empty', 'next', 'blocked', 'dateEnd',
  'city', 'cityOmitted', 'center', 'level', 'status', 'windows', 'slotKey', 'label', 'openingMode',
  'startDate', 'startTime', 'timezone', 'method', 'address']

// Jackson serializes absent record components as null. A template override must skip those fields.
export function mergeSettings(base: Settings, custom?: Partial<Settings> | null): Settings {
  const overrides = Object.fromEntries(Object.entries(custom ?? {}).filter(([, value]) => value != null))
  return { ...base, ...overrides, rules: { ...base.rules, ...custom?.rules } }
}

export function buildDraft(name: string, remarks: string, settings: Settings, template?: Template): Draft {
  const base = template?.defaults
  const rules = Object.fromEntries(Object.entries(settings.rules).filter(([key, value]) => value && value !== base?.rules[key]))
  const custom: Partial<Settings> = Object.fromEntries(fields
    .filter(key => settings[key] !== base?.[key] && settings[key])
    .map(key => [key, settings[key]]))
  if (Object.keys(rules).length) custom.rules = rules
  return {
    name, remarks: remarks || null, templateId: template?.id ?? null, templateVersion: template?.version ?? null,
    custom: Object.keys(custom).length ? custom : null,
  }
}

export function differences(a: Settings | undefined, b: Settings | undefined) {
  const rows = fields.map(key => ({ key: String(key), before: a?.[key], after: b?.[key] }))
  for (const key of new Set([...Object.keys(a?.rules ?? {}), ...Object.keys(b?.rules ?? {})])) {
    rows.push({ key: 'rules.' + key, before: a?.rules[key], after: b?.rules[key] })
  }
  return rows.filter(row => (row.before || null) !== (row.after || null))
}

// These are manual lookup links only. Never use them to populate a request or a registration address.
export function officialDirectory(brand?: string, exam?: string) {
  if (brand === 'IELTS' && (exam === 'IELTS Academic' || exam === 'IELTS General Training'))
    return { mode: 'IELTS', url: 'https://ielts.org/test-centres' } as const
  if (brand === 'Goethe' && exam === 'Goethe-Zertifikat')
    return { mode: 'GOETHE', url: 'https://www.goethe.de/en/spr/prf.html' } as const
}
export type Directory = NonNullable<ReturnType<typeof officialDirectory>>

export interface Evidence {
  planId: number
  version: number
  countryId: number
  typeId: number
  configHash: string
  checkedAt: string
  verification: Plan['verification']
  access: { taskId: number; requestId: number; permissionId: number; httpStatus: number; finishedAt: string } | null
  firstReview: {
    taskId: number; batchId: number; status: string; result: string | null; resolvedBy: number | null
    resolvedAt: string | null; validRows: number | null; issueRows: number | null
  } | null
  examples: { sessionId: number; examDate: string; total: number }[]
}
