import { webLink } from '../../public/exams/model.ts'

/**
 * 考点–考试关联（B02/B04 后台维护接口）的纯逻辑：表单校验、时间转换与文案键。
 * 接口契约见 Project/doc/AI_REZEPTION_API.md 第 3 节。
 */
export interface Association {
  id: number
  centerId: number
  typeId: number
  levelId: number | null
  sourceUrl: string
  verifiedAt: string
  enabled: boolean
  version: number
}

export interface AssociationRow {
  typeId: number | null
  levelId: number | null
  sourceUrl: string
  /** `datetime-local` 的 UTC 文本 `YYYY-MM-DDTHH:mm`。 */
  verifiedAt: string
  enabled: boolean
}

/** 关联的等级必须与考试类型的适用等级一致：不分等级时留空；已关联等级时必选且属于该类型。 */
export function levelOptions(
  type: { levelIds: number[] } | undefined,
  levels: { id: number; name: string }[],
): { id: number; name: string }[] {
  if (!type || type.levelIds.length === 0) return []
  return levels.filter(level => type.levelIds.includes(level.id))
}

export function emptyAssociation(): AssociationRow {
  return { typeId: null, levelId: null, sourceUrl: '', verifiedAt: '', enabled: true }
}

export function associationRow(row: Association): AssociationRow {
  return {
    typeId: row.typeId,
    levelId: row.levelId,
    sourceUrl: row.sourceUrl,
    verifiedAt: toLocalUtc(row.verifiedAt),
    enabled: row.enabled,
  }
}

/** 服务器 Instant → `datetime-local` 文本（UTC，与页面提示一致）。 */
export function toLocalUtc(instant: string): string {
  const date = new Date(instant)
  if (!Number.isFinite(date.valueOf())) return ''
  return date.toISOString().slice(0, 16)
}

const LOCAL_UTC = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/

/**
 * `datetime-local` 文本 → UTC Instant；格式非法或日期溢出（如 2026-02-31）时返回 null。
 * 这里按 UTC 解释输入，与页面标注及后端 `@PastOrPresent` 校验一致。
 */
export function parseLocalUtc(value: string): Date | null {
  const match = LOCAL_UTC.exec(value)
  if (!match) return null
  const [, year, month, day, hour, minute] = match
  const date = new Date(Date.UTC(Number(year), Number(month) - 1, Number(day), Number(hour), Number(minute)))
  if (!Number.isFinite(date.valueOf())) return null
  if (date.getUTCFullYear() !== Number(year) || date.getUTCMonth() !== Number(month) - 1
    || date.getUTCDate() !== Number(day) || date.getUTCHours() !== Number(hour) || date.getUTCMinutes() !== Number(minute)) {
    return null
  }
  return date
}

/** 表单值 → 请求体；`version` 仅在更新时出现。 */
export function associationPayload(row: AssociationRow, editing?: Association) {
  if (row.typeId == null) return null
  const at = parseLocalUtc(row.verifiedAt)
  if (!at) return null
  const payload: Record<string, unknown> = {
    typeId: row.typeId,
    levelId: row.levelId,
    sourceUrl: row.sourceUrl.trim(),
    verifiedAt: at.toISOString(),
    enabled: row.enabled,
  }
  if (editing) payload.version = editing.version
  return payload
}

/** 返回 `admin.*` 文案键；空字符串表示通过。 */
export function validateAssociation(
  row: AssociationRow,
  type: { levelIds: number[] } | undefined,
): string {
  if (row.typeId == null) return 'invalid'
  if (!type) return 'invalid'
  if (type.levelIds.length === 0 && row.levelId != null) return 'levelMismatch'
  if (type.levelIds.length > 0) {
    if (row.levelId == null) return 'levelRequired'
    if (!type.levelIds.includes(row.levelId)) return 'levelMismatch'
  }
  if (!row.sourceUrl.trim() || !webLink(row.sourceUrl.trim())) return 'invalidSource'
  if (row.sourceUrl.includes('#')) return 'invalidSource'
  const at = parseLocalUtc(row.verifiedAt)
  if (!at) return 'verifiedMissing'
  // 服务端要求 @PastOrPresent：核验时间不能晚于当前时刻（留 1 分钟时钟余量）。
  if (at.valueOf() > Date.now() + 60_000) return 'verifiedFuture'
  return ''
}
