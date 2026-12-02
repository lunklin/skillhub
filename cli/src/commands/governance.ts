import { governanceQuerySchema } from '../clients/governance-query'
import { SkillHubClient } from '../clients/skillhub-client'
import { resolveRegistry, resolveToken } from '../services/registry-service'
import { EXIT } from '../shared/constants'
import { CliError } from '../shared/errors'
import { printResult } from '../shared/output'
import { ConfigStore } from '../stores/config-store'
import { CredentialsStore } from '../stores/credentials-store'

interface GovernanceCommandOptions {
  registry?: string | undefined
  token?: string | undefined
  json?: boolean | undefined
}

function isGovernanceRegistry(registry: string): boolean {
  try {
    const url = new URL(registry)
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password && !/[?#]/.test(registry)
  } catch {
    return false
  }
}

async function governanceClient(options: GovernanceCommandOptions): Promise<SkillHubClient> {
  const registry = resolveRegistry(options, process.env, await new ConfigStore().read())
  if (!isGovernanceRegistry(registry)) {
    throw new CliError('governance requires an HTTP(S) registry URL without credentials, query, or fragment', EXIT.usage)
  }
  const token = resolveToken(options, process.env, undefined) ?? await new CredentialsStore().getToken(registry)
  if (!token) {
    throw new CliError('not logged in', EXIT.auth, { registry, next: 'run `skillhub login` with a governance asset read token' })
  }
  return new SkillHubClient(registry, token)
}

export async function governanceCommand(
  action: string,
  options: GovernanceCommandOptions,
  input: Record<string, unknown>
): Promise<string> {
  const fields = Object.fromEntries(Object.entries(input).filter(([, value]) => value !== undefined))
  if (action === 'mcp') {
    if (options.json || Object.keys(fields).length) {
      throw new CliError('governance mcp accepts registry and authentication options only', EXIT.usage)
    }
    const client = await governanceClient(options)
    const { serveGovernanceMcp } = await import('./governance-mcp')
    await serveGovernanceMcp(client)
    return ''
  }

  const parsed = governanceQuerySchema.safeParse({ ...fields, action })
  if (!parsed.success) {
    const issue = parsed.error.issues[0]
    const invalidField = issue?.path[0]
    const message = invalidField === 'action'
      ? 'expected governance action assets, version, dependencies, impact, or mcp'
      : typeof invalidField === 'string'
        ? `invalid or missing governance option for ${invalidField}`
        : 'unsupported options for the governance action'
    throw new CliError(message, EXIT.usage, { next: 'run `skillhub help governance`' })
  }

  const client = await governanceClient(options)
  const data = await client.readGovernance(parsed.data)
  return options.json ? printResult({ ok: true, data }, true) : JSON.stringify(data, null, 2)
}
