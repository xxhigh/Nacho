// 풀이 Tip 과목 목록. 시험 영역 순서와 같으며, 문서 번들(tips.ts)과 분리해 라우터·사이드바에서 가볍게 씁니다.
export interface TipSubject { key: string; name: string }

export const TIP_SUBJECTS: TipSubject[] = [
  { key: 'verbal-comprehension', name: '언어이해' },
  { key: 'data-interpretation', name: '자료해석' },
  { key: 'creative-math', name: '창의수리' },
  { key: 'verbal-reasoning', name: '언어추리' },
  { key: 'sequence-reasoning', name: '수열추리' },
]

export function tipSubject(key: unknown): TipSubject | undefined {
  return TIP_SUBJECTS.find(subject => subject.key === key)
}

export function tipPath(key: string = TIP_SUBJECTS[0]!.key): string {
  return `/tips/${key}`
}
