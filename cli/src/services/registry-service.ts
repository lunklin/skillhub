import { EXIT } from '../shared/constants'
import { CliError } from '../shared/errors'
import { isOfficialRegistry } from '../shared/registry-scope'

export { isOfficialRegistry, isWithinRegistryScope, isAllowedOfficialDestination } from '../shared/registry-scope'

export function resolveRegistry(
  args: { registry?: string | undefined },
  env: NodeJS.ProcessEnv,
  config: { registry?: string | undefined }
): string {
  const selected = args.registry || env.SKILLHUB_REGISTRY || config.registry
  if (!selected) throw new CliError('Registry is not configured; specify --registry or configure a trusted registry', EXIT.usage)
  if (!args.registry && isOfficialRegistry(selected)) {
    throw new CliError('The saved public registry requires explicit authorization: select it with --registry or configure a trusted registry', EXIT.usage)
  }
  return normalizeRegistry(selected)
}

export type TokenSource = 'argument' | 'environment' | 'stored'

export interface ResolvedToken {
  token: string
  source: TokenSource
}

export function resolveTokenWithSource(
  args: { token?: string | undefined },
  env: NodeJS.ProcessEnv,
  storedToken?: string | undefined
): ResolvedToken | undefined {
  if (args.token) return { token: args.token, source: 'argument' }
  if (env.SKILLHUB_TOKEN) return { token: env.SKILLHUB_TOKEN, source: 'environment' }
  if (storedToken) return { token: storedToken, source: 'stored' }
  return undefined
}

export function resolveToken(
  args: { token?: string | undefined },
  env: NodeJS.ProcessEnv,
  storedToken?: string | undefined
): string | undefined {
  return resolveTokenWithSource(args, env, storedToken)?.token
}

function normalizeRegistry(registry: string): string {
  return registry.replace(/\/+$/, '')
}
