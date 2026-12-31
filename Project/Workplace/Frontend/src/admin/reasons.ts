// Translate backend review, collection and scheduler reason codes for display.
// Unknown codes keep their raw text so operators can still search for them.
export interface ReasonInfo {
  key: string
  params?: Record<string, string>
}

const known = new Set([
  // Review tasks
  'VERIFY_FIRST_RECORDS', 'VERIFY_MANUAL', 'ROW_REQUIRES_REVIEW', 'AMBIGUOUS_DUPLICATE',
  'CONFLICTING_WINDOWS', 'ARCHIVE_TIMEZONE_REQUIRED', 'POSSIBLE_RESCHEDULE', 'TOO_MANY_WINDOWS',
  'MANUAL_RECORD', 'AMBIGUOUS_LOCATION', 'REGISTRATION_CONFLICT', 'STATUS_CONFLICT',
  'MISSING_TWICE', 'SOURCE_HIDDEN',
  // Collection and scheduler
  'ACCESS_DENIED', 'RATE_LIMIT', 'TEMPORARY', 'STRUCTURE_CHANGED', 'UNEXPECTED_HTTP', 'PAGE_LIMIT',
  'TARGET_OR_RESPONSE_REJECTED', 'WORKER_INTERRUPTED', 'PROCESSING_ERROR', 'PERMIT_CHANGED', 'BACKOFF',
  'SOURCE_DISABLE', 'SOURCE_DISCARD', 'SOURCE_ENABLE', 'SOURCE_ONLINE_TEST', 'SOURCE_PUBLISH',
  'SOURCE_REVIEW', 'SOURCE_REVOKE', 'SCOPE_DISABLED', 'SCOPE_CHANGED', 'RESTART',
  'CHECK_BATCH', 'CHECK_LOCAL_RESUME', 'VERIFY_COMMIT', 'VERIFIED_COMMIT', 'SCOPE_MISMATCH',
  'MISSING_RULE', 'LABEL_SCOPE_MISMATCH', 'MISSING_NEXT',
])

export function reasonInfo(reason: string | null | undefined): ReasonInfo | null {
  const code = reason?.trim()
  if (!code) return null
  const missing = /^MISSING_(\d+)_OF_(\d+)$/.exec(code)
  if (missing) return { key: 'admin.reason.MISSING', params: { missing: missing[1]!, total: missing[2]! } }
  if (known.has(code)) return { key: 'admin.reason.' + code }
  return { key: 'admin.reason.unknown', params: { code } }
}
