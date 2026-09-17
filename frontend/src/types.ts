export interface Block { html: string; text: string; formulas: string[] }
export interface Choice { number: number; content: Block }
export interface Content { question: Block; passage: Block; choices: Choice[] }
export interface Exam { id: string; title: string; sourceKey: string; durationMinutes: number; questionCount: number; reviewCount: number }
export interface Question { id: string; number: number; content: Content; selected: number[]; flagged: boolean; multiple: boolean }
export interface Attempt {
  id: string; examId: string; title: string; serverTime: string; startedAt: string;
  deadlineAt: string; submittedAt: string | null; score: number | null; questions: Question[]
}
export interface Review { id: string; number: number; content: Content; selected: number[]; answers: number[]; correct: boolean; explanation: Block; tips: Block }
export interface Result { id: string; title: string; score: number; total: number; submittedAt: string; questions: Review[] }
export interface SavedAttempt { id: string; token: string; title: string; createdAt: string; submitted: boolean }
export interface ImportReport { exams: number; imported: number; needsReview: number; errors: string[] }
export interface Issue { title: string; sourceKey: string; number: number; issues: string[] }
