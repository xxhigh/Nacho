export function formatSolvingTime(milliseconds: number | null | undefined): string {
  if (milliseconds == null) return '없음'
  const seconds = Math.max(0, Math.floor(milliseconds / 1000))
  return `${Math.floor(seconds / 60).toString().padStart(2, '0')}:${(seconds % 60).toString().padStart(2, '0')}`
}
