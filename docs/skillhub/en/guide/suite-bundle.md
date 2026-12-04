---
description: "Preview and confirm a Suite creation or update from a Bundle, and recover an interrupted import."
---

# Import Skill Suites with Bundles

A Suite Bundle uploads one ZIP or folder to create a Suite or create a new version from a published base. SkillHub first shows the member diff. Member publication and review start only after explicit confirmation.

For installation and Agent usage, start with [Skill Suites](./skill-suites). This page is for authors importing content. `SUITE.yaml` (`kind: SkillSuiteBundle`) is distinct from the conceptual `suite.yaml` (`kind: SkillSuite`) definition.

## Audience and Prerequisites

This page is for Suite authors. Consumers should read [Skill Suites](/en/guide/skill-suites) and do not need a Bundle. Prepare write access to the target namespace, a complete member list, an entry member, and a valid `SKILL.md` for each packaged member. Referenced members must already be published and accessible.

Import publishes member versions and creates a Suite draft. It neither installs into a local Agent nor skips member review. For creation, ensure the Suite coordinate is unused. For updates, record the base version and provide the full new member list, not just a delta.

## Recovering an Interrupted Import

| Operation status | Meaning and next step |
| --- | --- |
| `RUNNING` | Member publication is in progress; inspect member rows |
| `WAITING_FOR_MEMBERS` | Follow member links to their publication or review state |
| `BLOCKED_RETRYABLE` | Inspect the affected member; scan failures and publication failures have different retry prompts. Restore permissions or namespace state first when blocked by authorization |
| `REPREVIEW_REQUIRED` | The plan or base changed; upload and preview again instead of confirming the old plan |
| `SUITE_DRAFT_CREATED` | Open the generated draft to continue Suite review and publication; the Suite is not yet published |
| `CANCELLED` | Suite creation has stopped; existing member versions and reviews are not automatically withdrawn and remain accessible through member links |

After refreshing, return to the same persistent operation. Do not create another Suite merely to resume. If the completed operation cannot open its draft, retain its operation ID for investigation; completion alone does not prove every result is accessible.


## Archive format

The archive root must contain exactly one `SUITE.yaml`. Every packaged member has its own directory with a root `SKILL.md`. Undeclared skills, overlapping directories, unsafe or duplicate paths, and configured file limits block preview.

```yaml
apiVersion: skillhub.iflytek.com/v1alpha1
kind: SkillSuiteBundle
metadata:
  namespace: global
  slug: clinical-workflow
spec:
  mode: CREATE
  version: 1.0.0
  displayName: Clinical workflow
  summary: Validate intake data and produce a summary
  overview: The entry Skill validates intake data using the shared dictionary.
  visibility: PUBLIC
  entry: "@global/intake"
  members:
    - skill: "@global/intake"
      package:
        path: skills/intake
        visibility: PUBLIC
    - skill: "@global/shared-dictionary"
      reference:
        version: 2.3.1
```

Each member uses one source. With `package`, provide the Skill directory. Specify visibility for a new Skill. Updating an existing Skill requires the owner, namespace administrator, or super administrator. With `reference`, pin an accessible `PUBLISHED` version. The source Skill and files stay in their registry location.

## Create, update, and review

Use `mode: CREATE` for a new coordinate. For `mode: UPDATE`, set `baseVersion` and describe the full desired member order. Omitted base members are removals. Preview shows `ADDED`, `UPDATED`, `UNCHANGED`, and `REMOVED`. Order and Entry Skill changes count as updates. At least one change is required to confirm. An update can inherit the summary and overview from the base version. Both fields need final values.

### Preview, confirm, and review

1. Choose local import on the create Suite or create version page.
2. Select a ZIP or a root folder containing `SUITE.yaml`.
3. Check the source, target version, relation, planned action, and errors and warnings for each member.
4. Acknowledge each member’s warnings. Acknowledge removals separately on update.
5. Confirm and read the saved operation progress. Resume after refresh. If access is revoked or the namespace becomes frozen, retry when the required conditions are restored.
6. After the required member publication and review actions finish, open the Suite draft and submit it under the Suite review process.

Preview creates no SkillVersion, review task, or SuiteVersion. Confirmation uses an `Idempotency-Key` and rechecks permissions, versions, references, and staged hashes.

## Deployment flags

Confirmation is disabled by default. Enable both server-side write paths for the complete workflow:

```bash
SKILLHUB_SUITE_BUNDLE_CONFIRMATION_ENABLED=true
SKILLHUB_SUITE_REVIEW_WRITES_ENABLED=true
```

The same protocol works against a self-hosted Registry and does not depend on a SaaS endpoint.
