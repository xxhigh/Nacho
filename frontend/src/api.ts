export class ApiError extends Error {
  constructor(public status: number, message: string) { super(message) }
}

export async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  let response: Response
  try {
    response = await fetch(`/api${path}`, {
      ...options,
      headers: {
        ...(options.body && !(options.body instanceof FormData) ? { 'Content-Type': 'application/json' } : {}),
        ...options.headers,
      },
      signal: options.signal ?? AbortSignal.timeout(path === '/admin/imports' ? 300_000 : 20_000),
    })
  } catch {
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
