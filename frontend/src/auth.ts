import { api, ApiError } from './api'

export interface AuthUser {
  id: string
  email: string
  displayName: string
  avatarUrl?: string
  admin?: boolean
}

export function isAdministrator(user: AuthUser | undefined): boolean {
  return user?.admin === true
}

let cachedUser: AuthUser | undefined
let resolved = false

export async function currentUser(force = false): Promise<AuthUser | undefined> {
  if (resolved && !force) return cachedUser
  try {
    cachedUser = await api<AuthUser>('/auth/me')
  } catch (error) {
    if (!(error instanceof ApiError) || error.status !== 401) throw error
    cachedUser = undefined
  }
  resolved = true
  return cachedUser
}

export function clearAuthenticationCache(): void {
  cachedUser = undefined
  resolved = false
}
