import { hasAuthorizedData } from '@/features/governance/authorized-query'
import { type ReactNode, useId } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from '@tanstack/react-router'
import { ApiError } from '@/api/client'
import { useAuth } from '@/features/auth/use-auth'
import { useCatalogCapabilities, type CatalogCapabilities } from '@/features/asset-catalog/api'
import { Button } from '@/shared/ui/button'
import { Label } from '@/shared/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/shared/ui/select'

export const catalogRoute = '/dashboard/assets'
export const assetRoute = '/dashboard/assets/$assetType/$stableId'
export const createRoute = '/dashboard/assets/new'
export const catalogSection = 'min-w-0 rounded-lg border border-border bg-card p-4'
export const sectionTitle = 'text-base font-semibold'
export const textLink = 'break-words underline underline-offset-4 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring'

export function CatalogLoading() {
  const { t } = useTranslation()
  return <p role="status" className="text-sm text-muted-foreground">{t('assetCatalog.loading')}</p>
}

export function CatalogError({ error, retry }: { error: unknown; retry?: () => void }) {
  const { t } = useTranslation()
  const status = error instanceof ApiError ? error.status : undefined
  const key = status === 401 || status === 403 ? 'denied'
    : status === 404 ? 'unavailable'
    : status === 409 ? 'conflict'
    : status === 400 ? 'invalid'
    : status === 503 ? 'disabled' : 'failed'
  return (
    <div role="alert" className="flex flex-wrap items-center gap-3 rounded-md border bg-muted/40 px-3 py-2 text-sm">
      <span className="text-destructive">{t(`assetCatalog.errors.${key}`)}</span>
      {retry && ![400, 401, 403, 404].includes(status ?? -1) && (
        <Button type="button" variant="outline" size="sm" onClick={retry}>{t('assetCatalog.retry')}</Button>
      )}
    </div>
  )
}

export function CatalogSession({ children }: {
  children: (actor: string, capabilities: CatalogCapabilities) => ReactNode
}) {
  const { user, isLoading } = useAuth()
  const actor = user?.userId ?? ''
  const capabilities = useCatalogCapabilities(actor, Boolean(actor))
  if (isLoading) return <CatalogLoading />
  if (!actor) return <CatalogError error={new ApiError('', 401)} />
  if (capabilities.isError) {
    return <CatalogError error={capabilities.error} retry={() => void capabilities.refetch()} />
  }
  if (!hasAuthorizedData(capabilities)) return <CatalogLoading />
  if (!capabilities.data.registryId) return <CatalogError error={new ApiError('', 503)} />
  return <div key={JSON.stringify([actor, capabilities.data.registryId])} className="min-w-0 space-y-6">
    {children(actor, capabilities.data)}
  </div>
}

export function CatalogBackLink() {
  const { t } = useTranslation()
  return <Link className={textLink} to={catalogRoute} search={{ page: 0 }}>{t('assetCatalog.back')}</Link>
}

export function CatalogSelect({ label, value, onChange, options, placeholder, required, disabled }: {
  label: string
  value: string
  onChange: (value: string) => void
  options: readonly { value: string; label: string }[]
  placeholder?: string
  required?: boolean
  disabled?: boolean
}) {
  const id = useId()
  return (
    <div className="grid min-w-0 gap-2">
      <Label htmlFor={id}>{label}</Label>
      <Select value={value} onValueChange={onChange} required={required} disabled={disabled}>
        <SelectTrigger id={id}><SelectValue placeholder={placeholder} /></SelectTrigger>
        <SelectContent>{options.map(option => (
          <SelectItem key={option.value} value={option.value}>{option.label}</SelectItem>
        ))}</SelectContent>
      </Select>
    </div>
  )
}
