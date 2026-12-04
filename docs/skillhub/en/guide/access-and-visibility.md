---
description: "Check platform roles, namespace membership, ownership, and resource visibility."
---

# Permissions and visibility

The signed-in account, its roles, and the resource state determine whether an action is available. Web sessions and CLI tokens grant access to a specific registry. An API token also has action scopes. See [accounts and access tokens](./account-access.html) for setup.

## Identify the role and its scope

| Identity | Scope | Example |
| --- | --- | --- |
| Platform role | Specific administrative actions for the instance | `SKILL_ADMIN` and `SUPER_ADMIN` can create team namespaces |
| Namespace role | Membership and duties in a specific namespace | An `OWNER` or `ADMIN` in an active team can manage members. Frozen and archived namespaces have separate governance rules |
| Skill owner | Ownership of a skill record | Read and maintain owned skills in My Skills. After an owner leaves a team, their owner access to those skills becomes read-only |

Review access also depends on the request type, the namespace, and the relationship between the reviewer and submitter. After submitting a request, use the [review guide](./review.html) to identify the eligible role. See [namespace governance](./namespace.html) for namespace actions.

## Find a skill by visibility

| Visibility | Where to find a published version |
| --- | --- |
| `PUBLIC` | Browse public, distributable versions in the market. Use an anonymous session to verify public access |
| `NAMESPACE_ONLY` | Sign in to the registry with an account that has access to the namespace |
| `PRIVATE` | Open the detail page with an authorized account. Owners can find the skill in My Skills. General market search excludes private skills |

When a detail page is readable, check the selected version's [publication and download state](./resource-states.html). A Suite installation plan also checks access to each pinned member and whether that member is available. If access is denied, verify the registry, coordinate, version, and membership. Then use the [find and install guide](./skill-discovery.html) to identify whether search, reading, or installation is restricted.

See the [namespace role enum](https://github.com/iflytek/skillhub/blob/main/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/namespace/NamespaceRole.java), [market search query](https://github.com/iflytek/skillhub/blob/main/server/skillhub-search/src/main/java/com/iflytek/skillhub/search/postgres/PostgresFullTextQueryService.java), and [skill lifecycle reference](https://github.com/iflytek/skillhub/blob/main/docs/14-skill-lifecycle.md).
