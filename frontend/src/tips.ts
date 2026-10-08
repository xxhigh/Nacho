import { TIP_SUBJECTS } from './tip-subjects'

// 풀이 Tip 문서는 빌드 시점에 src/content/tips/*.md 를 번들합니다.
// 파일명은 `<과목>_<순번>_<제목>.md` 형식이며, 과목별로 묶어 제공합니다.
const sources = import.meta.glob('./content/tips/*.md', { query: '?raw', import: 'default', eager: true }) as Record<string, string>

export interface TipDocument { subjectKey: string; order: number; title: string; markdown: string }

function parse(path: string, markdown: string): TipDocument | undefined {
  const file = path.split('/').pop()?.replace(/\.md$/, '') ?? ''
  const [subjectName, orderText, ...rest] = file.split('_')
  const subject = TIP_SUBJECTS.find(candidate => candidate.name === subjectName)
  if (!subject) return undefined
  const heading = markdown.match(/^#\s+(.+?)\s*$/m)?.[1]
  return {
    subjectKey: subject.key,
    order: Number.parseInt(orderText ?? '', 10) || 0,
    title: heading ?? rest.join('_') ?? file,
    markdown,
  }
}

export const TIP_DOCUMENTS: TipDocument[] = Object.entries(sources)
  .flatMap(([path, markdown]) => parse(path, markdown) ?? [])
  .sort((a, b) => a.order - b.order || a.title.localeCompare(b.title, 'ko'))

export function tipsFor(subjectKey: string): TipDocument[] {
  return TIP_DOCUMENTS.filter(document => document.subjectKey === subjectKey)
}
