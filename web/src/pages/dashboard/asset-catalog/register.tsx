import { type FormEvent, useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { getRouteApi } from '@tanstack/react-router'
import { useTranslation } from 'react-i18next'
import { ApiError } from '@/api/client'
import { assetTypes, catalogApi, risks, visibilities, type CatalogCapabilities, type RegistrationInput } from '@/features/asset-catalog/api'
import { DashboardPageHeader } from '@/shared/components/dashboard-page-header'
import { Button } from '@/shared/ui/button'
import { Input } from '@/shared/ui/input'
import { Label } from '@/shared/ui/label'
import { DraftFields, field, opaqueIdPattern, versionInput } from './draft-fields'
import { assetRoute, CatalogBackLink, CatalogError, CatalogSelect, CatalogSession, catalogSection, createRoute } from './shared'

const route = getRouteApi(createRoute)
const descriptorTypes = assetTypes.filter(type => type !== 'skill' && type !== 'suite' && type !== 'knowledge')

export function RegisterAssetPage() {
  const { t } = useTranslation()
  return <div className="min-w-0 space-y-6">
    <CatalogBackLink />
    <DashboardPageHeader title={t('assetCatalog.register')} />
    <CatalogSession>{(actor, capability) => capability.draftNamespaces.length ? (
      <RegisterForm actor={actor} capability={capability} />
    ) : <CatalogError error={new ApiError('', 403)} />}</CatalogSession>
  </div>
}

function RegisterForm({ actor, capability }: { actor: string; capability: CatalogCapabilities }) {
  const { t } = useTranslation()
  const navigate = route.useNavigate()
  const client = useQueryClient()
  const register = useMutation({ mutationFn: catalogApi.register, retry: false, meta: { skipGlobalErrorHandler: true } })
  const [external, setExternal] = useState(false)
  const [assetType, setType] = useState('')
  const [namespace, setNamespace] = useState('')
  const [authorityId, setAuthority] = useState('')
  const [risk, setRisk] = useState('low')
  const [visibility, setVisibility] = useState('PRIVATE')
  const [invalidDefinition, setInvalidDefinition] = useState(false)

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const selectedType = (external ? assetTypes : descriptorTypes).find(value => value === assetType)
    const selectedRisk = risks.find(value => value === risk)
    const selectedVisibility = visibilities.find(value => value === visibility)
    if (register.isPending || !selectedType || !selectedRisk || !selectedVisibility
      || !namespace || (external && !authorityId)) return

    const form = new FormData(event.currentTarget)
    const version = versionInput(form, external, selectedType)
    setInvalidDefinition(!version)
    if (!version) return
    const common = {
      assetType: selectedType, namespace, risk: selectedRisk, visibility: selectedVisibility,
      name: field(form, 'name'),
      businessCategory: field(form, 'businessCategory') || undefined,
      version,
    }
    const draft: RegistrationInput = external
      ? { ...common, sourceMode: 'external', authorityId, externalAssetId: field(form, 'externalAssetId') }
      : { ...common, sourceMode: 'descriptor' }
    register.mutate(draft, {
      onSuccess: ({ asset, version }) => {
        void client.invalidateQueries({ queryKey: catalogApi.scope(actor, capability.registryId) })
        void navigate({
          to: assetRoute,
          params: asset.assetRef,
          search: { versionId: version.versionRef.immutableVersionId },
        })
      },
    })
  }

  return <form onSubmit={submit} className={`${catalogSection} max-w-2xl`} aria-busy={register.isPending}>
    <fieldset className="grid gap-4" disabled={register.isPending}>
      <CatalogSelect label={t('assetCatalog.fields.sourceMode')} value={external ? 'external' : 'descriptor'}
        onChange={value => { setExternal(value === 'external'); setType('') }} disabled={register.isPending}
        options={['descriptor', ...(capability.externalAuthorities.length ? ['external'] : [])].map(value => ({
          value, label: t(`assetCatalog.sourceMode.${value}`),
        }))} />
      <div className="grid gap-4 sm:grid-cols-2">
        <CatalogSelect label={t('assetCatalog.fields.assetType')} value={assetType} onChange={setType}
          required disabled={register.isPending} placeholder={t('assetCatalog.select')}
          options={(external ? assetTypes : descriptorTypes).map(value => ({ value, label: t(`assetCatalog.assetType.${value}`) }))} />
        <CatalogSelect label={t('assetCatalog.fields.namespace')} value={namespace} onChange={setNamespace}
          required disabled={register.isPending} placeholder={t('assetCatalog.select')}
          options={capability.draftNamespaces.map(value => ({ value, label: value }))} />
      </div>
      <div className="grid gap-2">
        <Label htmlFor="catalog-register-name">{t('assetCatalog.fields.name')}</Label>
        <Input id="catalog-register-name" name="name" maxLength={256} required />
      </div>
      <div className="grid gap-2">
        <Label htmlFor="catalog-register-category">{t('assetCatalog.fields.businessCategory')}</Label>
        <Input id="catalog-register-category" name="businessCategory" maxLength={128} />
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <CatalogSelect label={t('assetCatalog.fields.risk')} value={risk} onChange={setRisk}
          disabled={register.isPending}
          options={risks.map(value => ({ value, label: t(`assetCatalog.risk.${value}`) }))} />
        <CatalogSelect label={t('assetCatalog.fields.visibility')} value={visibility} onChange={setVisibility}
          disabled={register.isPending}
          options={visibilities.map(value => ({ value, label: t(`assetCatalog.visibility.${value}`) }))} />
      </div>
      {external && <div className="grid gap-4 sm:grid-cols-2">
        <CatalogSelect label={t('assetCatalog.fields.authorityId')} value={authorityId} onChange={setAuthority}
          required disabled={register.isPending} placeholder={t('assetCatalog.select')}
          options={capability.externalAuthorities.map(value => ({ value, label: value }))} />
        <div className="grid gap-2">
          <Label htmlFor="catalog-external-id">{t('assetCatalog.fields.externalAssetId')}</Label>
          <Input id="catalog-external-id" name="externalAssetId" required maxLength={128} pattern={opaqueIdPattern} />
        </div>
      </div>}
      <DraftFields external={external} assetType={assetType} ownerId={actor} />
      {invalidDefinition && <p role="alert" className="text-sm text-destructive">{t('assetCatalog.governance.invalidDefinition')}</p>}
      {register.isError && <CatalogError error={register.error} />}
      <div><Button type="submit" disabled={!assetType || !namespace || (external && !authorityId)}>
        {t(register.isPending ? 'assetCatalog.saving' : 'assetCatalog.saveDraft')}
      </Button></div>
    </fieldset>
  </form>
}
