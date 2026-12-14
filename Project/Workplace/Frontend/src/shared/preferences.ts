export const locales = ['zh-CN', 'en'] as const
export const themes = ['system', 'light', 'dark'] as const
export type Locale = typeof locales[number]
export type Theme = typeof themes[number]

export function resolveLocale(saved: string | null, browser: string): Locale {
  if (saved === 'zh-CN' || saved === 'en') return saved
  return /^zh(?:-|$)/i.test(browser) ? 'zh-CN' : 'en'
}

export function resolveTheme(saved: string | null): Theme {
  return saved === 'light' || saved === 'dark' ? saved : 'system'
}

export function load(key: string) {
  try {
    return localStorage.getItem('examtracker.' + key)
  } catch {
    return null
  }
}

export function save(key: string, value: string) {
  try {
    localStorage.setItem('examtracker.' + key, value)
  } catch {
    // In restricted browsing contexts keep the current in-memory choice.
  }
}
