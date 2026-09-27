export class ApiError extends Error {
  constructor(public status: number, message: string) { super(message) }
}

let csrfTokenRequest: Promise<string> | undefined

export function clearCsrfToken(): void {
  csrfTokenRequest = undefined
}

async function csrfToken(): Promise<string> {
  csrfTokenRequest ??= fetch('/api/auth/csrf', { credentials: 'same-origin', cache: 'no-store' })
    .then(async response => {
      if (!response.ok) throw new ApiError(response.status, '로그인 상태를 확인해주세요.')
      const data = await response.json() as { token?: string }
      if (!data.token) throw new ApiError(0, '요청 보안 토큰을 받지 못했습니다.')
      return data.token
    })
    .catch(error => {
      csrfTokenRequest = undefined
      throw error
    })
  return csrfTokenRequest
}

export async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  let response: Response
  try {
    const method = (options.method ?? 'GET').toUpperCase()
    const headers = new Headers(options.headers)
    if (options.body && !(options.body instanceof FormData)) headers.set('Content-Type', 'application/json')
    if (!['GET', 'HEAD', 'OPTIONS', 'TRACE'].includes(method)) headers.set('X-CSRF-TOKEN', await csrfToken())
    response = await fetch(`/api${path}`, {
      ...options,
      credentials: options.credentials ?? 'same-origin',
      headers,
      signal: options.signal ?? AbortSignal.timeout(path === '/admin/imports' ? 300_000 : 20_000),
    })
  } catch (error) {
    if (error instanceof ApiError) throw error
    throw new ApiError(0, '서버에 연결하지 못했습니다. 연결을 확인한 후 다시 시도해주세요.')
  }
  if (!response.ok) {
    const data = await response.json().catch(() => ({})) as { message?: string }
    throw new ApiError(response.status, data.message ?? `요청을 처리하지 못했습니다 (${response.status}). 다시 시도해주세요.`)
  }
  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}

export const errorMessage = (error: unknown) => error instanceof Error ? error.message : '요청을 처리하지 못했습니다. 다시 시도해주세요.'
