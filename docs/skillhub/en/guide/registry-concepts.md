---
description: "Distinguish skills, published versions, pinned Suite members, and Bundle import declarations."
---

# Registry resources and versions

The registry stores skill packages, versions, suites, and their distribution rules. An Agent reads skills from the installation directory and runs them in its own environment. Publication, scanning, and installation records each describe a separate action. Verify execution in the target Agent.

| Resource | What it stores | When to use it |
| --- | --- | --- |
| Skill | A coordinate in a namespace, such as `@research/summarize`, and the skill's version history | Find, maintain, or install one skill |
| Skill version | A version identifier, a package, and that version's presentation snapshot | Reproduce an installation or inspect a release's files |
| Skill Suite version | Pinned member versions and an entry skill | Install a group of skills with versions selected to work together |
| Suite Bundle | Member declarations for import and any included skill packages | Preview member changes, import members, and prepare a Suite draft |

Publishing a newer skill version leaves the members pinned by existing Suites unchanged. If a member is withdrawn or inaccessible, the Suite keeps its historical snapshot. A new installation plan may be unavailable.

A namespace defines where a resource belongs. Check the registry as well as the coordinate. Two instances can each have a skill named `@research/summarize`. To reproduce the installed content, record the registry URL, coordinate, and version. For a Suite, record its coordinate and version.

## Related guides

- [Find and install skills](./skill-discovery.html)
- [Manage skill suites](./skill-suites.html)
- [Import a Suite Bundle](./suite-bundle.html)
- [Permissions and visibility](./access-and-visibility.html)
- [Skill and review states](./resource-states.html)

See the [skill lifecycle reference](https://github.com/iflytek/skillhub/blob/main/docs/14-skill-lifecycle.md), [Suite installation query](https://github.com/iflytek/skillhub/blob/main/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/suite/SkillSuiteQueryService.java), and [Bundle operation status enum](https://github.com/iflytek/skillhub/blob/main/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/suite/bundle/SkillSuiteBundleOperationStatus.java).
