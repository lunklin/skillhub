import { Link } from '@tanstack/react-router'
import { useTranslation } from 'react-i18next'
import { siteReleaseNotes, type SiteReleaseNote } from '@/i18n/site-release-notes'
import { formatLocalDateTime } from '@/shared/lib/date-time'
import { cn } from '@/shared/lib/utils'

function ReleaseNote({ release, latest }: { release: SiteReleaseNote; latest?: boolean }) {
  const { t, i18n } = useTranslation()
  const language = i18n.resolvedLanguage ?? 'en'
  const localizedContent = release.content[language]
  const content = localizedContent ?? release.content.en
  const contentLanguage = localizedContent ? language : 'en'
  const date = formatLocalDateTime(release.publishedAt, language, { dateStyle: 'long', timeZone: 'UTC' })

  return (
    <article className={cn('space-y-4 [overflow-wrap:anywhere]', latest && 'rounded-xl border bg-card p-5 text-card-foreground sm:p-6')}>
      <header className="space-y-1">
        {latest && <p className="text-sm font-medium text-muted-foreground">{t('siteReleaseNotes.latest')}</p>}
        <h2 className={cn('font-mono font-semibold', latest ? 'text-3xl' : 'text-xl')}>{release.version}</h2>
        <time className="block text-sm text-muted-foreground" dateTime={release.publishedAt}>{date}</time>
      </header>
      <ul lang={contentLanguage} className="list-disc space-y-2 pl-5 leading-relaxed">
        {content.changes.map(change => <li key={change}>{change}</li>)}
      </ul>
      {content.action && (
        <p className="leading-relaxed">
          <strong className="font-semibold">{t('siteReleaseNotes.nextStep')}</strong>{' '}
          <span lang={contentLanguage}>{content.action}</span>
        </p>
      )}
      {release.guideSection && (
        <Link
          to="/operation-guide"
          hash={release.guideSection}
          className="inline-flex min-h-9 items-center rounded-sm text-sm font-medium underline underline-offset-4 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring"
        >
          {t('operationGuide.title')}
        </Link>
      )}
    </article>
  )
}

export function ReleaseNotesPage() {
  const { t } = useTranslation()
  const [latest, ...history] = [...siteReleaseNotes].sort(
    (a, b) => Date.parse(b.publishedAt) - Date.parse(a.publishedAt),
  )

  return (
    <div className="mx-auto max-w-3xl space-y-8">
      <h1 className="font-heading text-3xl font-semibold tracking-tight">{t('siteReleaseNotes.title')}</h1>
      {latest ? (
        <>
          <ReleaseNote release={latest} latest />
          {history.map(release => (
            <div key={release.version} className="border-t pt-6">
              <ReleaseNote release={release} />
            </div>
          ))}
        </>
      ) : (
        <p className="rounded-xl border bg-card p-5 text-muted-foreground sm:p-6">{t('siteReleaseNotes.empty')}</p>
      )}
    </div>
  )
}
