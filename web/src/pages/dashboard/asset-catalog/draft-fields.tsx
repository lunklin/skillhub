import { useId } from 'react'
import { useTranslation } from 'react-i18next'
import { type DraftInput } from '@/features/asset-catalog/api'
import { Input } from '@/shared/ui/input'
import { Label } from '@/shared/ui/label'
import { Textarea } from '@/shared/ui/textarea'

export const opaqueIdPattern = '[A-Za-z0-9][A-Za-z0-9._:+\\-]{0,127}'

export function field(data: FormData, name: string) {
  const value = data.get(name)
  return typeof value === 'string' ? value.trim() : ''
}

export function versionInput(data: FormData, external: boolean): DraftInput {
  const resolvedVersion = field(data, 'resolvedVersion')
  return external
    ? { resolvedVersion, externalRevision: field(data, 'externalRevision') }
    : { resolvedVersion, descriptor: { description: field(data, 'description') } }
}

export function DraftFields({ external, initial }: { external: boolean; initial?: DraftInput }) {
  const { t } = useTranslation()
  const prefix = useId()
  return <>
    <div className="grid gap-2">
      <Label htmlFor={`${prefix}-version`}>{t('assetCatalog.fields.resolvedVersion')}</Label>
      <Input id={`${prefix}-version`} name="resolvedVersion" maxLength={128} pattern={opaqueIdPattern}
        required defaultValue={initial?.resolvedVersion} />
    </div>
    {external ? <div className="grid gap-2">
      <Label htmlFor={`${prefix}-revision`}>{t('assetCatalog.fields.externalRevision')}</Label>
      <Input id={`${prefix}-revision`} name="externalRevision" maxLength={128}
        aria-describedby={`${prefix}-help`} required pattern={opaqueIdPattern} defaultValue={initial?.externalRevision} />
      <p id={`${prefix}-help`} className="text-xs text-muted-foreground">{t('assetCatalog.revisionHelp')}</p>
    </div> : <div className="grid gap-2">
      <Label htmlFor={`${prefix}-description`}>{t('assetCatalog.fields.description')}</Label>
      <Textarea id={`${prefix}-description`} name="description" maxLength={2048} required
        defaultValue={initial?.descriptor?.description} />
    </div>}
  </>
}
