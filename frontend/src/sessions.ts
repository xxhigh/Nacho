import type { SavedAttempt } from './types'

const key = 'skct.attempts.v1'

export function sessions(ownerId?: string): SavedAttempt[] {
  try {
    const value: unknown = JSON.parse(localStorage.getItem(key) ?? '[]')
    return Array.isArray(value) ? value.filter((item): item is SavedAttempt =>
      typeof item?.id === 'string' && typeof item?.token === 'string' && typeof item?.title === 'string'
      && (ownerId === undefined || item.ownerId === ownerId)) : []
  } catch { return [] }
}

export function remember(attempt: SavedAttempt): void {
  localStorage.setItem(key, JSON.stringify([attempt, ...sessions().filter(item => item.id !== attempt.id)]))
}

export function credential(id: string): SavedAttempt {
  const session = sessions().find(item => item.id === id)
  if (!session) throw new Error('이 브라우저에 응시 기록이 없습니다. 시험 목록에서 새로 시작해주세요.')
  return session
}

export function tokenHeader(id: string): Record<string, string> {
  return { 'X-Attempt-Token': credential(id).token }
}

export function markSubmitted(id: string): void {
  const session = credential(id)
  remember({ ...session, submitted: true })
}
