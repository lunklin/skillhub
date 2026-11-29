import type { SitePresentationSettings } from '@/api/site-presentation'
import { withBasePath } from '@/shared/lib/base-path'
import { cn } from '@/shared/lib/utils'
import { BrandMark } from './brand-mark'

export const CHEERY_SITE_NAME = 'Cheery SkillHub 長霖能力中心'
const CHEERY_BRAND_ZH = '長霖能力中心'

export function SiteHeaderBrand({
  settings,
  compact = false,
}: {
  settings: SitePresentationSettings
  compact?: boolean
}) {
  const siteName = settings.siteName?.trim() || CHEERY_SITE_NAME
  const isDefaultCheeryName = siteName === CHEERY_SITE_NAME

  return (
    <span
      className={cn(
        'flex min-w-0 flex-col items-start gap-1 sm:flex-row sm:items-center',
        compact ? 'sm:gap-2.5' : 'sm:gap-3 min-[1440px]:gap-3.5',
      )}
    >
      {settings.logoUrl ? (
        <BrandMark alt="" className={compact ? 'h-8 w-8 shrink-0' : 'h-10 w-10 shrink-0 sm:h-11 sm:w-11'} />
      ) : (
        <span className="cheery-brand-logo-frame inline-flex max-w-full shrink-0 items-center rounded-lg dark:px-2.5 dark:py-1">
          <img
            alt=""
            src={withBasePath('/brand/cheery-logo.png')}
            width={788}
            height={222}
            className={cn(
              'h-auto max-w-full object-contain',
              compact
                ? 'w-36 sm:w-44 lg:w-48'
                : 'w-36 min-[390px]:w-48 sm:w-60 md:w-[17rem] xl:w-52 min-[1360px]:w-60 min-[1440px]:w-[17rem] 2xl:w-[18.5rem]',
            )}
          />
        </span>
      )}
      <span
        aria-hidden
        className={cn(
          'cheery-brand-divider hidden shrink-0 rounded-full sm:block',
          compact ? 'h-8 w-[2px]' : 'h-9 w-[2px] min-[1440px]:h-11',
        )}
      />
      {isDefaultCheeryName ? (
        <span className={cn('flex min-w-0 max-w-full flex-col justify-center gap-0.5 leading-none sm:gap-1', !compact && 'sm:shrink-0')} title={siteName}>
          <span className="inline-flex min-w-0 max-w-full items-center gap-1 min-[390px]:gap-1.5">
            <span aria-hidden className="cheery-brand-gem h-1.5 w-1.5 shrink-0 rotate-45 rounded-[1px]" />
            <span
              className={cn(
                'truncate sm:overflow-visible font-bold uppercase tracking-[0.02em] min-[390px]:tracking-[0.13em] min-[1440px]:tracking-[0.15em]',
                compact ? 'text-[10px]' : 'text-[9px] min-[390px]:text-[10.5px] sm:text-[11px] min-[1440px]:text-[12.5px]',
              )}
            >
              <span className="cheery-brand-en-primary">Cheery</span>
              <span aria-hidden className="hidden min-[390px]:inline opacity-45">{' ·'}</span>
              {' '}
              <span className="cheery-brand-en-secondary font-semibold">SkillHub</span>
            </span>
          </span>
          {' '}
          <span
            lang="zh-Hant"
            className={cn(
              'cheery-brand-zh [overflow-wrap:anywhere] font-semibold leading-snug tracking-[0.08em] min-[390px]:tracking-[0.13em] sm:whitespace-nowrap min-[1440px]:tracking-[0.15em]',
              compact ? 'text-sm sm:text-base' : 'text-[14px] min-[390px]:text-[16px] sm:text-[18px] min-[1440px]:text-[22px]',
            )}
          >
            {CHEERY_BRAND_ZH}
          </span>
          <span aria-hidden className={cn('cheery-brand-rule hidden rounded-full sm:block', compact ? 'h-[1.5px] w-10' : 'h-[2px] w-14 min-[1440px]:w-16')} />
        </span>
      ) : (
        <span
          className={cn(
            'cheery-brand-zh min-w-0 [overflow-wrap:anywhere] font-semibold leading-tight tracking-[0.04em]',
            compact ? 'text-sm sm:text-base' : 'text-sm sm:text-lg min-[1440px]:text-[20px]',
          )}
          title={siteName}
        >
          {siteName}
        </span>
      )}
    </span>
  )
}
