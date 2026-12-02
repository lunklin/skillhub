import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js'
import { StdioServerTransport } from '@modelcontextprotocol/sdk/server/stdio.js'
import type { CallToolResult } from '@modelcontextprotocol/sdk/types.js'
import {
  governanceAssetFilters, governanceRelationOptions, governanceVersionOptions, type GovernanceQuery
} from '../clients/governance-query'
import type { SkillHubClient } from '../clients/skillhub-client'
import { CLI_VERSION } from '../shared/constants'
import { renderError } from '../shared/output'

export async function serveGovernanceMcp(client: SkillHubClient): Promise<void> {
  const server = new McpServer({ name: 'skillhub-governance', version: CLI_VERSION })
  const annotations = { readOnlyHint: true, destructiveHint: false }

  async function read(query: GovernanceQuery): Promise<CallToolResult> {
    try {
      const data = await client.readGovernance(query)
      return { structuredContent: data, content: [{ type: 'text', text: JSON.stringify(data) }] }
    } catch (error) {
      return { isError: true, content: [{ type: 'text', text: renderError(error, true) }] }
    }
  }

  server.registerTool('list_assets', {
    description: 'List visible governance assets using catalog filters and zero-based pagination.',
    inputSchema: governanceAssetFilters,
    annotations
  }, filters => read({ ...filters, action: 'assets' }))

  server.registerTool('get_asset_version', {
    description: 'Read a visible asset at its exact immutable version ID.',
    inputSchema: governanceVersionOptions,
    annotations
  }, version => read({ ...version, action: 'version' }))

  server.registerTool('list_dependencies', {
    description: 'List visible dependencies of an exact asset version.',
    inputSchema: governanceRelationOptions,
    annotations
  }, version => read({ ...version, action: 'dependencies' }))

  server.registerTool('get_impact', {
    description: 'List visible versions that depend on an exact asset version.',
    inputSchema: governanceRelationOptions,
    annotations
  }, version => read({ ...version, action: 'impact' }))

  await server.connect(new StdioServerTransport())
}
