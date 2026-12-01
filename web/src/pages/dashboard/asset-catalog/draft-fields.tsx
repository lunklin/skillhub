import { useId } from 'react'
import { useTranslation } from 'react-i18next'
import type { components } from '@/api/generated/schema'
import { assetTypes, type DraftInput } from '@/features/asset-catalog/api'
import { Input } from '@/shared/ui/input'
import { Label } from '@/shared/ui/label'
import { Textarea } from '@/shared/ui/textarea'

type Schemas = components['schemas']
type DraftDefaults = { descriptor?: Schemas['Descriptor'] | null; resolvedVersion: string; externalRevision?: string; edges?: Schemas['EdgeRequest'][] }

export const opaqueIdPattern = '[A-Za-z0-9][A-Za-z0-9._:+\\-]{0,127}'
const contractFields = ['purpose', 'input', 'output', 'acceptance', 'handoff'] as const
const edgeKinds = [
  'entry', 'invokes', 'member', 'requires', 'implements', 'consumes', 'produces', 'uses_tool', 'references',
] as const satisfies readonly Schemas['EdgeRequest']['kind'][]

export function field(data: FormData, name: string) {
  const value = data.get(name)
  return typeof value === 'string' ? value.trim() : ''
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
}

function list<T>(value: string, decode: (item: unknown) => T | undefined): T[] | undefined {
  try {
    const parsed: unknown = JSON.parse(value)
    if (!Array.isArray(parsed)) return undefined
    const items = parsed.map(decode)
    return items.every(item => item !== undefined) ? items : undefined
  } catch {
    return undefined
  }
}

function step(input: unknown): Schemas['Step'] | undefined {
  if (!isRecord(input) || Object.keys(input).length !== 5) return
  const { stepId, type, dependsOn, humanConfirmation, errorHandoff } = input
  if (typeof stepId !== 'string' || typeof type !== 'string' || typeof humanConfirmation !== 'boolean'
    || typeof errorHandoff !== 'string' || !Array.isArray(dependsOn)
    || !dependsOn.every((id: unknown): id is string => typeof id === 'string')) return
  return { stepId, type, dependsOn, humanConfirmation, errorHandoff }
}

function edge(input: unknown): Schemas['EdgeRequest'] | undefined {
  if (!isRecord(input)) return
  const { to, kind, role, required, stepId, displaySnapshot } = input
  const edgeKind = edgeKinds.find(value => value === kind)
  if (!isRecord(to) || !isRecord(to.assetRef) || typeof to.immutableVersionId !== 'string'
    || !edgeKind || typeof role !== 'string' || typeof required !== 'boolean'
    || (stepId !== undefined && typeof stepId !== 'string')
    || (displaySnapshot !== undefined && typeof displaySnapshot !== 'string')) return
  const { registryId, stableId, assetType: type } = to.assetRef
  const assetType = assetTypes.find(value => value === type)
  if (!assetType || typeof registryId !== 'string' || typeof stableId !== 'string') return
  return { to: { assetRef: { registryId, assetType, stableId }, immutableVersionId: to.immutableVersionId },
    kind: edgeKind, role, required, stepId, displaySnapshot }
}

export function versionInput(data: FormData, external: boolean, assetType: string, initial?: DraftDefaults): DraftInput | undefined {
  const resolvedVersion = field(data, 'resolvedVersion')
  const relations = field(data, 'edges')
  const edges = relations ? list(relations, edge) : undefined
  if (relations && !edges) return undefined
  const original = initial?.edges?.map(item => JSON.stringify(edge(item))).sort()
  const edited = edges?.map(item => JSON.stringify(item)).sort()
  const changedEdges = JSON.stringify(original) === JSON.stringify(edited) ? undefined : edges
  if (external) return { resolvedVersion, externalRevision: field(data, 'externalRevision'), edges: changedEdges }

  const descriptor: Schemas['DescriptorRequest'] = { description: field(data, 'description') }
  if (assetType === 'workflow') {
    const goal = field(data, 'goal')
    const trigger = field(data, 'trigger')
    const entryStepId = field(data, 'entryStepId')
    const stepsText = field(data, 'steps')
    if (goal || trigger || entryStepId || stepsText) {
      const steps = list(stepsText, step)
      if (!goal || !trigger || !entryStepId || !steps?.length) return undefined
      descriptor.workflow = { goal, ownerId: field(data, 'ownerId'), trigger, entryStepId, steps }
    }
  }
  if (assetType === 'contract') {
    const contract = {
      purpose: field(data, 'purpose'), input: field(data, 'input'), output: field(data, 'output'),
      acceptance: field(data, 'acceptance'), handoff: field(data, 'handoff'),
    }
    const values = Object.values(contract)
    if (values.some(Boolean)) {
      if (!values.every(Boolean)) return undefined
      descriptor.contract = contract
    }
  }
  return { resolvedVersion, descriptor, edges: changedEdges }
}

export function DraftFields({ external, assetType, ownerId, initial, edits }: {
  external: boolean; assetType: string; ownerId: string; initial?: DraftDefaults; edits?: ReadonlyMap<string, string>
}) {
  const { t } = useTranslation()
  const prefix = useId()
  const workflow = initial?.descriptor?.workflow
  const contract = initial?.descriptor?.contract
  const edges = initial?.edges
  const value = (name: string, saved?: string) => edits?.get(name) ?? saved
  return <>
    <div className="grid gap-2">
      <Label htmlFor={`${prefix}-version`}>{t('assetCatalog.fields.resolvedVersion')}</Label>
      <Input id={`${prefix}-version`} name="resolvedVersion" maxLength={128} pattern={opaqueIdPattern}
        required defaultValue={value('resolvedVersion', initial?.resolvedVersion)} />
    </div>
    {external ? <div className="grid gap-2">
      <Label htmlFor={`${prefix}-revision`}>{t('assetCatalog.fields.externalRevision')}</Label>
      <Input id={`${prefix}-revision`} name="externalRevision" maxLength={128}
        aria-describedby={`${prefix}-help`} required pattern={opaqueIdPattern} defaultValue={value('externalRevision', initial?.externalRevision)} />
      <p id={`${prefix}-help`} className="text-xs text-muted-foreground">{t('assetCatalog.revisionHelp')}</p>
    </div> : <div className="grid gap-2">
      <Label htmlFor={`${prefix}-description`}>{t('assetCatalog.fields.description')}</Label>
      <Textarea id={`${prefix}-description`} name="description" maxLength={2048} required
        defaultValue={value('description', initial?.descriptor?.description)} />
    </div>}
    {!external && assetType === 'workflow' && <fieldset className="grid gap-3 border-t pt-3">
      <legend className="px-1 text-sm font-medium">{t('assetCatalog.governance.workflow')}</legend>
      <input type="hidden" name="ownerId" value={ownerId} />
      {(['goal', 'trigger', 'entryStepId'] as const).map(name => <div className="grid gap-2" key={name}>
        <Label htmlFor={`${prefix}-${name}`}>{t(`assetCatalog.governance.fields.${name}`)}</Label>
        <Input id={`${prefix}-${name}`} name={name} defaultValue={value(name, workflow?.[name])} maxLength={name === 'entryStepId' ? 128 : 2048} />
      </div>)}
      <div className="grid gap-2">
        <Label htmlFor={`${prefix}-steps`}>{t('assetCatalog.governance.steps')}</Label>
        <Textarea id={`${prefix}-steps`} name="steps" className="font-mono" rows={5}
          aria-describedby={`${prefix}-step-help`} defaultValue={value('steps', workflow ? JSON.stringify(workflow.steps, null, 2) : undefined)} />
        <p id={`${prefix}-step-help`} className="text-xs text-muted-foreground">{t('assetCatalog.governance.stepsHelp')}</p>
      </div>
    </fieldset>}
    {!external && assetType === 'contract' && <fieldset className="grid gap-3 border-t pt-3">
      <legend className="px-1 text-sm font-medium">{t('assetCatalog.governance.contract')}</legend>
      {contractFields.map(name => <div className="grid gap-2" key={name}>
        <Label htmlFor={`${prefix}-${name}`}>{t(`assetCatalog.governance.fields.${name}`)}</Label>
        <Textarea id={`${prefix}-${name}`} name={name} defaultValue={value(name, contract?.[name])} maxLength={2048} />
      </div>)}
    </fieldset>}
    <div className="grid gap-2">
      <Label htmlFor={`${prefix}-edges`}>{t('assetCatalog.governance.edgeDefinition')}</Label>
      <Textarea id={`${prefix}-edges`} name="edges" rows={5} className="font-mono"
        aria-describedby={`${prefix}-edge-help`} defaultValue={value('edges', edges ? JSON.stringify(edges, null, 2) : undefined)} />
      <p id={`${prefix}-edge-help`} className="text-xs text-muted-foreground">{t('assetCatalog.governance.edgesHelp')}</p>
    </div>
  </>
}
