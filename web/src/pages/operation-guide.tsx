import { Link } from '@tanstack/react-router'
import { useTranslation } from 'react-i18next'

const sections = [
  { id: 'sign-in', steps: ['access', 'login'] },
  { id: 'find-a-skill', steps: ['search', 'details'] },
  { id: 'install-a-skill', steps: ['prepare', 'copy', 'target', 'run', 'verify'] },
  { id: 'publish-a-skill', steps: ['prepare', 'submit', 'track'] },
] as const

const linkClassName = 'inline-flex min-h-9 items-center rounded-sm text-sm font-medium underline underline-offset-4 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring'

export function OperationGuidePage() {
  const { t } = useTranslation()

  return (
    <div className="mx-auto max-w-3xl space-y-8 [overflow-wrap:anywhere]">
      <h1 className="font-heading text-3xl font-semibold tracking-tight">{t('operationGuide.title')}</h1>
      {sections.map(({ id, steps }) => (
        <section key={id} id={id} aria-labelledby={`${id}-heading`} className="scroll-mt-28 space-y-3 border-t pt-5">
          <h2 id={`${id}-heading`} className="font-heading text-xl font-semibold">
            {t(`operationGuide.sections.${id}.title`)}
          </h2>
          <ol className="list-decimal space-y-2 pl-6 leading-relaxed">
            {steps.map(step => <li key={step}>{t(`operationGuide.sections.${id}.steps.${step}`)}</li>)}
          </ol>
          {id === 'find-a-skill' && (
            <Link to="/search" search={{ q: '', sort: 'relevance', page: 0, starredOnly: false }} className={linkClassName}>
              {t('nav.marketplace')}
            </Link>
          )}
          {id === 'publish-a-skill' && (
            <div className="flex flex-wrap gap-x-5 gap-y-1">
              <Link to="/dashboard/publish" className={linkClassName}>{t('publish.title')}</Link>
              <Link to="/dashboard/skills" className={linkClassName}>{t('mySkills.title')}</Link>
            </div>
          )}
        </section>
      ))}
    </div>
  )
}
