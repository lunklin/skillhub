import type { OperationGuideSection } from '@/features/operation-guide/sections'

interface ReleaseNoteContent {
  changes: readonly [string, ...string[]]
  action?: string
}

export interface SiteReleaseNote {
  version: string
  publishedAt: string
  content: {
    zh: ReleaseNoteContent
    en: ReleaseNoteContent
    [language: string]: ReleaseNoteContent | undefined
  }
  guideSection?: OperationGuideSection
}

export const siteReleaseNotes: readonly SiteReleaseNote[] = []
