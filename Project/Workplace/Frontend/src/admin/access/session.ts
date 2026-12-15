import { ref } from 'vue'

export interface Account {
  id: number
  version: number
  username: string
  role: 'ADMIN' | 'SUPER_ADMIN'
  enabled: boolean
  mustChangePassword: boolean
}
interface Token { headerName: string; token: string }

export const user = ref<Account>()
export const notice = ref('')
let csrf: Token | undefined

export class HttpError extends Error {
  readonly status: number
  constructor(status: number) {
    super(String(status))
    this.status = status
  }
}

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const response = await fetch('/api/v1/' + path, {
    credentials: 'same-origin', cache: 'no-store', redirect: 'error',
    signal: AbortSignal.timeout(15000), ...options,
  })
  if (!response.ok) throw new HttpError(response.status)
  return response.status === 204 ? undefined as T : response.json()
}

function clear(message: string) {
  csrf = undefined
  user.value = undefined
  notice.value = message
}

export async function restore() {
  try {
    const account = await request<Account>('auth/me')
    csrf = await request<Token>('auth/csrf')
    user.value = account
    notice.value = ''
  } catch (e) {
    if (!(e instanceof HttpError && e.status === 401)) throw e
    clear('')
  }
}

export async function login(username: string, password: string) {
  const token = await request<Token>('auth/csrf')
  await request('auth/login', {
    method: 'POST', headers: { [token.headerName]: token.token },
    body: new URLSearchParams({ username, password }),
  })
  await restore()
  if (!user.value) throw new Error('Session unavailable')
}

// Never repeat a write automatically. An expired session may fail CSRF before authentication.
async function authenticated<T>(path: string, method: string, data?: unknown): Promise<T> {
  const account = user.value
  if (!account || !csrf) throw new HttpError(401)
  const headers = new Headers()
  if (method !== 'GET') headers.set(csrf.headerName, csrf.token)
  const body = data instanceof Blob ? data : JSON.stringify(data)
  if (body !== undefined) headers.set('Content-Type', body instanceof Blob ? 'application/octet-stream' : 'application/json')
  try {
    return await request<T>(path, { method, headers, body })
  } catch (e) {
    if (account === user.value && e instanceof HttpError) {
      if (e.status === 401) clear('expired')
      if (e.status === 403) {
        try {
          const current = await request<Account>('auth/me')
          if (account === user.value) {
            if (current.id !== account.id || current.version !== account.version) clear('expired')
            else {
              const token = await request<Token>('auth/csrf')
              if (account === user.value) csrf = token
            }
          }
        } catch (check) {
          if (account === user.value && check instanceof HttpError && check.status === 401) clear('expired')
        }
      }
    }
    throw e
  }
}

export function api<T>(path: string, method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE' = 'GET', data?: unknown) {
  return authenticated<T>('admin/' + path, method, data)
}

export async function logout() {
  await authenticated('auth/logout', 'POST')
  clear('')
}

export async function changePassword(currentPassword: string, newPassword: string) {
  await authenticated('auth/password', 'POST', { currentPassword, newPassword })
  // The account version changed. Invalidate the old cookie before the next sign-in.
  try { await logout() } finally { clear('changed') }
}

export function validPassword(password: string) {
  return !!password.trim() && password.length >= 12 && new TextEncoder().encode(password).length <= 72
}
