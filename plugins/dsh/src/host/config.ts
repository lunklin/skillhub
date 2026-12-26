import Schema from '@deepseek-ai/schemastery';
import type { SkillHubConfig } from './types.js';

export const Config: Schema<{ registryUrl?: string | null; approvedOfficialRegistryUrl?: string | null; discoveryEnabled?: boolean | null; savedRegistries?: SkillHubConfig['savedRegistries'] | null; detailTabs?: Partial<SkillHubConfig['detailTabs']> | null }, SkillHubConfig, 'volatile-defined'> = Schema.object({
  registryUrl: Schema.string().default('').description('SkillHub Registry base URL; an empty value disconnects the source.'),
  approvedOfficialRegistryUrl: Schema.string().default('').description('Explicitly approved official Registry URL; consent applies only to that exact source.'),
  discoveryEnabled: Schema.boolean().default(false).description('Enable task discovery for a verification registry with the discovery endpoint enabled.'),
  // ConfigForms rehydrates this JSON schema in the browser: callbacks cannot cross that boundary.
  savedRegistries: Schema.array(Schema.object({
    name: Schema.string().pattern(/\S/u).required(),
    url: Schema.string().required(),
  })).default([]),
  detailTabs: Schema.object({
    versions: Schema.union(['auto', 'show', 'hide']).default('auto'),
    securityAudit: Schema.union(['auto', 'show', 'hide']).default('auto'),
    reviews: Schema.union(['auto', 'show', 'hide']).default('auto'),
  }).default({}),
}).default({}).volatile();
