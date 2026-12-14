import type { Locale } from './preferences.ts'

const english = new Intl.DateTimeFormat('en-GB', {
  year: 'numeric', month: 'short', day: 'numeric', timeZone: 'UTC',
})

// Exam and registration dates are calendar values in the publisher's location.
export function displayDate(isoDate: string, locale: Locale): string {
  const date = new Date(isoDate + 'T00:00:00Z')
  if (!Number.isFinite(date.valueOf()) || date.toISOString().slice(0, 10) !== isoDate)
    throw new RangeError('Invalid calendar date')
  return locale === 'zh-CN'
    ? `${date.getUTCFullYear()}年${date.getUTCMonth() + 1}月${date.getUTCDate()}日`
    : english.format(date)
}

export function registrationStart(date: string, time: string | null, locale: Locale) {
  return displayDate(date, locale) + (time ? ' ' + time.slice(0, 5) : '')
}

export function adminTime(instant: string, timeZone = 'Asia/Shanghai') {
  const format = new Intl.DateTimeFormat('en-GB', {
    year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZone,
  })
  const p = Object.fromEntries(format.formatToParts(new Date(instant)).map(x => [x.type, x.value]))
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}`
}
