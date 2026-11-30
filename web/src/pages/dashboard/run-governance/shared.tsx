import { useId, type ComponentProps } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '@/api/client'
import { Button } from '@/shared/ui/button'
import { Input } from '@/shared/ui/input'
import { Label } from '@/shared/ui/label'

export function RunStatusLoading() {
  const { t } = useTranslation()
  return <p role="status" className="text-sm text-muted-foreground">{t('common.loading')}</p>
}

export function RunRequestError({ error, retry }: { error: unknown; retry?: () => void }) {
  const { t } = useTranslation()
  const status = error instanceof ApiError ? error.status : undefined
  const key = status === 401 || status === 403 ? 'denied'
    : status === 404 ? 'unavailable'
    : status === 400 ? 'invalid'
    : status === 409 ? 'conflict'
    : status === 503 ? 'disabled' : 'failed'
  return <div role="alert" className="flex flex-wrap items-center gap-3 rounded-md border bg-muted/40 p-3 text-sm">
    <span className="text-destructive">{t(`runGovernance.errors.${key}`)}</span>
    {retry && (status === undefined || status >= 500) &&
      <Button type="button" variant="outline" size="sm" onClick={retry}>{t('assetCatalog.retry')}</Button>}
  </div>
}

export function RunField({ label, ...input }: ComponentProps<typeof Input> & { label: string }) {
  const id = useId()
  return <div className="grid min-w-0 gap-2">
    <Label htmlFor={id}>{label}</Label>
    <Input {...input} id={id} />
  </div>
}

export function formText(form: FormData, key: string) {
  const value = form.get(key)
  return typeof value === 'string' ? value.trim() : ''
}

export function utcInstant(value: string) {
  if (!/^\d{4}-\d\d-\d\dT\d\d:\d\d(?::\d\d)?$/.test(value)) return undefined
  const millis = Date.parse(`${value}Z`)
  if (!Number.isFinite(millis)) return undefined
  const iso = new Date(millis).toISOString()
  return iso.startsWith(value) ? iso : undefined
}
