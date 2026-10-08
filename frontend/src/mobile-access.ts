export const MOBILE_ACCESS_QUERY = '(max-width: 47.999rem)'

export function isMobileViewport(): boolean {
  return window.matchMedia(MOBILE_ACCESS_QUERY).matches
}

export function isMobileAllowedPath(path: string): boolean {
  return path === '/login' || path === '/history' || path === '/tips' || path.startsWith('/tips/') || path.startsWith('/results/')
}
