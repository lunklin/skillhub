import { Client } from '@modelcontextprotocol/sdk/client/index.js'
import { StdioClientTransport } from '@modelcontextprotocol/sdk/client/stdio.js'
import { afterEach, beforeEach, describe, expect, test } from 'bun:test'
import { rm } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import { ConfigStore } from '../../src/stores/config-store'
import { CredentialsStore } from '../../src/stores/credentials-store'
import { runCli } from '../helpers/run-cli'
import { createTempHome } from '../helpers/temp-env'

describe('governance CLI queries', () => {
  const catalog = '/registry/api/v1/governance/assets'
  const exactPath = `${catalog}/skill/9007199254740995/versions/00201`
  const exactOptions = ['--asset-type', 'skill', '--stable-id', '9007199254740995', '--version-id', '00201']
  const received: Array<{ url: URL; method: string; authorization: string | null }> = []
  let fixture: Awaited<ReturnType<typeof createTempHome>>
  let server: ReturnType<typeof Bun.serve>
  let registry: string

  beforeEach(async () => {
    received.length = 0
    fixture = await createTempHome()
    server = Bun.serve({
      hostname: '127.0.0.1',
      port: 0,
      fetch(request) {
        const url = new URL(request.url)
        const authorization = request.headers.get('authorization')
        received.push({ url, method: request.method, authorization })

        if (authorization === 'Bearer limited') {
          return Response.json({ code: 403, msg: 'access denied', requestId: 'governance-request' }, { status: 403 })
        }
        if (authorization === 'Bearer malformed') return Response.json({ code: 0 })
        if (url.pathname === catalog) {
          return Response.json({ code: 0, data: { items: [], total: 0, page: 1, size: 8 } })
        }
        if ([exactPath, `${exactPath}/dependencies`, `${exactPath}/impact`].includes(url.pathname)) {
          return Response.json({ code: 0, data: { immutableVersionId: '00201' } })
        }
        return new Response(null, { status: 404 })
      }
    })
    registry = `${server.url.origin}/registry`
    await new ConfigStore(fixture.home).setRegistry(registry)
    await new CredentialsStore(fixture.home).setToken(registry, 'catalog-reader')
  })

  afterEach(async () => {
    server.stop(true)
    await Promise.all([fixture.home, fixture.cwd].map(path => rm(path, { recursive: true, force: true })))
  })

  function run(args: readonly string[]) {
    return runCli(['governance', ...args, '--json'], { HOME: fixture.home, USERPROFILE: fixture.home }, { cwd: fixture.cwd })
  }

  async function withMcp(check: (client: Client) => Promise<void>, token?: string) {
    const client = new Client({ name: 'governance-test', version: '1.0.0' })
    const entry = fileURLToPath(new URL('../../src/index.ts', import.meta.url))
    const transport = new StdioClientTransport({
      command: process.execPath,
      args: [entry, 'governance', 'mcp'],
      cwd: fixture.cwd,
      env: { HOME: fixture.home, USERPROFILE: fixture.home, ...(token ? { SKILLHUB_TOKEN: token } : {}) }
    })
    try {
      await client.connect(transport)
      await check(client)
    } finally {
      await client.close()
    }
  }

  test('lists assets with the configured registry, its stored token and the REST filters', async () => {
    const result = await run([
      'assets', '--query', '001', '--asset-type', 'workflow', '--namespace', 'team-a', '--owner-id', '0007',
      '--business-category', 'Team & Finance', '--state', 'approved', '--source-mode', 'external', '--page', '1', '--size', '8'
    ])
    expect(result.exitCode).toBe(0)
    expect(result.stderr).toBe('')
    expect(JSON.parse(result.stdout)).toEqual({ ok: true, data: { items: [], total: 0, page: 1, size: 8 } })
    expect(received).toHaveLength(1)
    const [request] = received
    expect(request?.method).toBe('GET')
    expect(request?.authorization).toBe('Bearer catalog-reader')
    expect(request?.url.pathname).toBe(catalog)
    expect(Object.fromEntries(request?.url.searchParams ?? [])).toEqual({
      q: '001', assetType: 'workflow', namespace: 'team-a', ownerId: '0007', businessCategory: 'Team & Finance',
      state: 'approved', sourceMode: 'external', page: '1', size: '8'
    })
  })

  test.each(['version', 'dependencies', 'impact'])('uses exact IDs and the %s endpoint', async action => {
    const path = action === 'version' ? exactPath : `${exactPath}/${action}`
    const query = action === 'version' ? [] : ['--depth', '2', '--page', '0', '--size', '3']
    const result = await run([action, ...exactOptions, ...query])
    expect(result.exitCode).toBe(0)
    expect(result.stderr).toBe('')
    expect(JSON.parse(result.stdout)).toEqual({ ok: true, data: { immutableVersionId: '00201' } })
    expect(received).toHaveLength(1)
    const [request] = received
    expect(request?.url.pathname).toBe(path)
    expect(Object.fromEntries(request?.url.searchParams ?? [])).toEqual(
      action === 'version' ? {} : { depth: '2', page: '0', size: '3' }
    )
  })

  test.each([
    { label: 'missing version ID', args: ['version', '--asset-type', 'skill', '--stable-id', '1'] },
    { label: 'floating version', args: ['version', '--asset-type', 'skill', '--stable-id', '1', '--version-id', 'latest'] },
    { label: 'unrelated option', args: ['version', ...exactOptions, '--page', '0'] },
    { label: 'invalid page size', args: ['assets', '--size', '101'] },
    { label: 'extra positional argument', args: ['assets', 'extra'] }
  ])('rejects invalid arguments before any request: $label', async ({ args }) => {
    const result = await run(args)
    expect(result.exitCode).toBe(5)
    expect(result.stdout).toBe('')
    expect(JSON.parse(result.stderr)).toMatchObject({ ok: false, exitCode: 5 })
    expect(received).toHaveLength(0)
  })

  test('does not reuse credentials from another registry scope', async () => {
    const result = await run(['assets', '--registry', `${server.url.origin}/different`])
    expect(result.exitCode).toBe(2)
    expect(result.stdout).toBe('')
    expect(JSON.parse(result.stderr)).toMatchObject({ message: 'not logged in', exitCode: 2 })
    expect(received).toHaveLength(0)
  })

  const invalidRegistryComponents = [
    { action: 'assets', component: 'password', value: 'synthetic-canary' },
    { action: 'assets', component: 'search', value: 'key=synthetic-canary' },
    { action: 'mcp', component: 'hash', value: 'synthetic-canary' }
  ] satisfies Array<{ action: string; component: 'password' | 'search' | 'hash'; value: string }>
  test.each(invalidRegistryComponents)('rejects registry $component before starting $action', async ({ action, component, value }) => {
    const registryUrl = new URL(registry)
    registryUrl[component] = value
    const args = ['governance', action, '--registry', registryUrl.href]
    if (action === 'assets') args.push('--json')
    const result = await runCli(args, { HOME: fixture.home, USERPROFILE: fixture.home }, { cwd: fixture.cwd })
    expect(result.exitCode).toBe(5)
    expect(result.stdout).toBe('')
    expect(result.stderr).toContain('governance requires an HTTP(S) registry URL')
    expect(result.stderr).not.toContain('synthetic-canary')
    expect(received).toHaveLength(0)
  })

  test('preserves the registry denial and request ID in stderr', async () => {
    const result = await run(['assets', '--token', 'limited'])
    expect(result.exitCode).toBe(2)
    expect(result.stdout).toBe('')
    expect(JSON.parse(result.stderr)).toMatchObject({
      ok: false, message: 'access denied', details: { requestId: 'governance-request' }
    })
    expect(result.stderr).not.toContain('limited')
    expect(received).toHaveLength(1)
  })

  test('does not report a malformed success response as a completed query', async () => {
    const result = await run(['assets', '--token', 'malformed'])
    expect(result.exitCode).toBe(1)
    expect(result.stdout).toBe('')
    expect(JSON.parse(result.stderr)).toMatchObject({ ok: false, message: 'registry returned an invalid governance response' })
  })

  test('stdio exposes only the four read tools and preserves the REST data and caller token', async () => {
    const version = { assetType: 'skill', stableId: '9007199254740995', immutableVersionId: '00201' }
    const query = await run(['assets', '--page', '1', '--size', '8'])
    expect(query.exitCode).toBe(0)
    await withMcp(async client => {
      const { tools } = await client.listTools()
      expect(tools.map(tool => tool.name).sort()).toEqual(['get_asset_version', 'get_impact', 'list_assets', 'list_dependencies'])
      expect(tools.every(tool => tool.annotations?.readOnlyHint === true)).toBe(true)
      const assetPage = await client.callTool({ name: 'list_assets', arguments: { page: 1, size: 8 } })
      expect(assetPage.structuredContent).toEqual(JSON.parse(query.stdout).data)
      const exact = await client.callTool({ name: 'get_asset_version', arguments: version })
      expect(exact.structuredContent).toEqual({ immutableVersionId: '00201' })
      const dependencies = await client.callTool({ name: 'list_dependencies', arguments: { ...version, depth: 2 } })
      expect(dependencies.structuredContent).toEqual(exact.structuredContent)
      const impact = await client.callTool({ name: 'get_impact', arguments: version })
      expect(impact.structuredContent).toEqual(exact.structuredContent)
    })
    expect(received.map(request => `${request.method} ${request.url.pathname}${request.url.search}`)).toEqual([
      `GET ${catalog}?page=1&size=8`, `GET ${catalog}?page=1&size=8`, `GET ${exactPath}`,
      `GET ${exactPath}/dependencies?depth=2`, `GET ${exactPath}/impact`
    ])
    expect(received.every(request => request.authorization === 'Bearer catalog-reader')).toBe(true)
  })

  test('stdio rejects a tool-supplied registry and preserves REST access denial', async () => {
    await withMcp(async client => {
      const invalid = await client.callTool({ name: 'list_assets', arguments: { registry: 'http://localhost:1' } })
      expect(invalid.isError).toBe(true)
      expect(received).toHaveLength(0)
      const denied = await client.callTool({ name: 'list_assets', arguments: {} })
      expect(denied.isError).toBe(true)
      expect(denied.structuredContent).toBeUndefined()
      expect(JSON.stringify(denied.content)).toContain('governance-request')
      expect(JSON.stringify(denied.content)).not.toContain('limited')
    }, 'limited')
    expect(received).toHaveLength(1)
  })

  test('a missing or invisible version returns the same REST error through CLI and MCP', async () => {
    const result = await run(['version', '--asset-type', 'skill', '--stable-id', '1', '--version-id', '2'])
    expect(result.exitCode).toBe(1)
    expect(result.stdout).toBe('')
    await withMcp(async client => {
      const denied = await client.callTool({
        name: 'get_asset_version', arguments: { assetType: 'skill', stableId: '1', immutableVersionId: '2' }
      })
      expect(denied.isError).toBe(true)
      expect(denied.structuredContent).toBeUndefined()
      expect(denied.content).toEqual([{ type: 'text', text: result.stderr }])
    })
    expect(received).toHaveLength(2)
  })
})
