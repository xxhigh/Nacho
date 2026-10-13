export interface Block { html: string; text: string; formulas: string[] }
export interface Choice { number: number; content: Block }
export interface Content { question: Block; passage: Block; choices: Choice[] }
export interface Exam { id: string; title: string; sourceKey: string; durationMinutes: number; questionCount: number; reviewCount: number }
export interface PracticeType { key: string; name: string; count: number }
export interface PracticeSubject { key: string; name: string; count: number; unclassifiedCount: number; types: PracticeType[] }
export interface Question { id: string; number: number; sourceNumber: number | null; sourceTitle: string | null; content: Content; selected: number[]; flagged: boolean; multiple: boolean; openedAt: string | null; completedAt: string | null; elapsedMillis: number | null; fastestElapsedMillis: number | null; pausedMillis: number }
export interface QuestionTiming { serverTime: string; openedAt: string; completedAt: string | null; elapsedMillis: number | null }
export interface QuestionReview { serverTime: string; reviewOpenedAt: string; answers: number[]; explanation: Block; tips: Block }
export interface ReviewClosed { serverTime: string; deadlineAt: string; sectionStartedAt: string | null; sectionDeadlineAt: string | null; pausedMillis: number }
export interface ExamSection {
  number: number; key: string; name: string; firstQuestion: number; lastQuestion: number;
  questionCount: number; answeredCount: number; status: 'completed' | 'current' | 'locked'
}
export interface Attempt {
  id: string; examId: string | null; mode: 'EXAM' | 'EXAM_PRACTICE' | 'PRACTICE'; title: string; serverTime: string; startedAt: string;
  deadlineAt: string; sectionStartedAt: string | null; sectionDeadlineAt: string | null; sectionDurationMinutes: number;
  currentSection: number; currentSectionName: string; totalQuestions: number; answeredCount: number;
  submittedAt: string | null; score: number | null; sections: ExamSection[]; questions: Question[];
  reviewQuestionId: string | null; reviewOpenedAt: string | null
}
export interface Review { id: string; number: number; sourceNumber: number | null; sourceTitle: string | null; content: Content; selected: number[]; answers: number[]; correct: boolean; explanation: Block; tips: Block; elapsedMillis: number | null }
export interface Result { id: string; mode: 'EXAM' | 'EXAM_PRACTICE' | 'PRACTICE'; title: string; score: number; total: number; submittedAt: string; questions: Review[] }
export interface SavedAttempt { id: string; token: string; title: string; createdAt: string; submitted: boolean; ownerId?: string }
export interface ImportReport { exams: number; imported: number; needsReview: number; errors: string[] }
export interface Issue { title: string; sourceKey: string; number: number; issues: string[] }
export interface ClassificationType { key: string; name: string }
export interface UnclassifiedQuestion {
  id: string; title: string; sourceKey: string; number: number; subjectKey: string; subjectName: string;
  content: Content; types: ClassificationType[]
}
export interface UnclassifiedPage { total: number; questions: UnclassifiedQuestion[] }
