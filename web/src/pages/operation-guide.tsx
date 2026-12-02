import type { ReactNode } from 'react'
import { Link } from '@tanstack/react-router'
import { useTranslation } from 'react-i18next'
import { operationGuideSections, type OperationGuideSection } from '@/features/operation-guide/sections'

const guideLinkClassName = 'inline-flex min-h-9 items-center rounded-sm text-sm font-medium underline underline-offset-4 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring'

export function OperationGuidePage() {
  const { t } = useTranslation()
  const sectionLinks: Partial<Record<OperationGuideSection, ReactNode>> = {
    'find-a-skill': (
      <Link to="/search" search={{ q: '', sort: 'relevance', page: 0, starredOnly: false }} className={guideLinkClassName}>
        {t('operationGuide.openSearch')}
      </Link>
    ),
    'publish-a-skill': (
      <div className="flex flex-wrap gap-x-5 gap-y-1">
        <Link to="/dashboard/publish" className={guideLinkClassName}>{t('publish.title')}</Link>
        <Link to="/dashboard/skills" className={guideLinkClassName}>{t('mySkills.title')}</Link>
      </div>
    ),
  }

  return (
    <div className="mx-auto max-w-3xl space-y-8">
      <h1 className="font-heading text-3xl font-semibold tracking-tight">{t('operationGuide.title')}</h1>
      <div className="space-y-6">
        {operationGuideSections.map(({ id, steps }) => (
          <section key={id} id={id} aria-labelledby={`${id}-heading`} className="scroll-mt-28 space-y-3 border-t pt-5">
            <h2 id={`${id}-heading`} className="font-heading text-xl font-semibold">
              {t(`operationGuide.sections.${id}.title`)}
            </h2>
            <ol className="list-decimal space-y-2 pl-6 leading-relaxed [overflow-wrap:anywhere]">
              {steps.map(step => (
                <li key={step}>{t(`operationGuide.sections.${id}.steps.${step}`)}</li>
              ))}
            </ol>
            {sectionLinks[id]}
          </section>
        ))}
      </div>
    </div>
  )
}
