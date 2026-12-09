export interface SiteReleaseNote {
  readonly version: string
  readonly publishedAt: string
  readonly summary: {
    readonly zh: string
    readonly en: string
    readonly [locale: string]: string | undefined
  }
}

export const siteReleaseNotes: readonly SiteReleaseNote[] = []
