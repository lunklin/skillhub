import { useTranslation } from 'react-i18next'
import { siteReleaseNotes, type SiteReleaseNote } from '@/i18n/site-release-notes'
import { formatLocalDateTime } from '@/shared/lib/date-time'
import { cn } from '@/shared/lib/utils'

function ReleaseNote({ release, latest }: { release: SiteReleaseNote; latest: boolean }) {
  const { i18n, t } = useTranslation()
  const language = i18n.resolvedLanguage ?? 'en'
  const summary = release.summary[language]
  const date = formatLocalDateTime(`${release.publishedAt}T00:00:00Z`, language, {
    dateStyle: 'long',
    timeZone: 'UTC',
  })

  return (
    <article className={cn('space-y-3', latest
      ? 'rounded-xl border border-border bg-card p-5 text-card-foreground sm:p-6'
      : 'border-t border-border pt-5')}>
      <header className="space-y-1">
        {latest && <p className="text-sm font-medium text-muted-foreground">{t('siteReleaseNotes.latest')}</p>}
        <h2 className={cn('font-heading font-semibold', latest ? 'text-3xl' : 'text-xl')}>{release.version}</h2>
        <time dateTime={release.publishedAt} className="block text-sm text-muted-foreground">{date}</time>
      </header>
      <p lang={summary === undefined ? 'en' : language} className="leading-relaxed">{summary ?? release.summary.en}</p>
    </article>
  )
}

export function ReleaseNotesPage() {
  const { t } = useTranslation()
  const releases = [...siteReleaseNotes].sort((first, second) => second.publishedAt.localeCompare(first.publishedAt))

  return (
    <div className="mx-auto max-w-3xl space-y-8 [overflow-wrap:anywhere]">
      <h1 className="font-heading text-3xl font-semibold tracking-tight">{t('siteReleaseNotes.title')}</h1>
      {releases.length === 0 ? (
        <p className="rounded-xl border border-border bg-card p-5 text-muted-foreground sm:p-6">{t('siteReleaseNotes.empty')}</p>
      ) : (
        <div className="space-y-6">
          {releases.map((release, index) => <ReleaseNote key={release.version} release={release} latest={index === 0} />)}
        </div>
      )}
    </div>
  )
}
