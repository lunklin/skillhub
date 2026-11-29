import type { SitePresentationSettings } from '@/api/site-presentation'
import { withBasePath } from '@/shared/lib/base-path'
import { BrandMark } from './brand-mark'

export const CHEERY_SITE_NAME = 'Cheery SkillHub 長霖能力中心'

export function SiteHeaderBrand({ settings }: { settings: SitePresentationSettings }) {
  const siteName = settings.siteName ?? CHEERY_SITE_NAME

  return (
    <>
      {settings.logoUrl ? (
        <BrandMark alt="" className="h-7 w-7 shrink-0" />
      ) : (
        <img alt="" src={withBasePath('/brand/cheery-logo.png')} width={788} height={222} className="h-auto w-12 shrink-0 rounded-sm bg-white p-1 sm:w-16" />
      )}
      <span className="min-w-0 [overflow-wrap:anywhere] text-xs leading-tight sm:text-sm" title={siteName}>{siteName}</span>
    </>
  )
}
