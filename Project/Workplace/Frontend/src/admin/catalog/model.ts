export interface Names { en: string; zh: string | null; local: string | null; de: string | null }
interface Base { id: number; version: number; enabled: boolean }
export interface Place extends Base { names: Names; code: string | null; timezone: string | null }
export interface Label extends Base { name: string }
export interface Center extends Label { timezone: string; officialUrl: string | null }
export interface ExamType extends Label { brandId: number; languageId: number; levelIds: number[] }
export interface Catalog { brands: Label[]; languages: Place[]; types: ExamType[]; levels: Label[] }
export interface Alias { id: number; name: string }

export function display(row: Place | Label, locale: string) {
  if ('name' in row) return row.name
  const name = locale === 'zh-CN' ? row.names.zh || row.names.local || row.names.en : row.names.en
  return row.code ? name + ' · ' + row.code : name
}
