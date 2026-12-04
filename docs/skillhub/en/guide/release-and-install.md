---
description: "Verify the same published version across author submission, review, and installation."
---

# Publish and install a version

This workflow covers submission, review, and verification by the installer. Identify the registry, the target namespace, the required [visibility](./access-and-visibility.html), and the Agent for acceptance.

| Stage | Actor | Action and result |
| --- | --- | --- |
| Submit | Author | Prepare `SKILL.md` and the package files using the [publication guide](./skill-publish.html). After submission, record the coordinate, target version, and current state in My Skills |
| Scan and review | Author and reviewer | Follow the [scan](./scanner.html) and [review](./review.html) workflow for public or namespace-only versions. Confirm publication for an uploaded private version. When [team-only automatic publication](./team-auto-publication.html) applies, check the system decision in the review record |
| Verify access | Installer | Open the detail page as the intended user and select the target version. Check the first public release in an anonymous session. For an update, confirm the displayed version matches the submitted version |
| Install and try | Installer | Follow the [find and install guide](./skill-discovery.html) to install that version. Check `SKILL.md` in the target directory and confirm the version. Verify the task result in the target Agent |

## Choose a Suite path

To reuse existing members, use the [Suite guide](./skill-suites.html) to choose pinned member versions and an entry skill. To import members, preview and confirm the changes using the [Bundle guide](./suite-bundle.html). Continue with Suite publication after the members are ready and the Suite draft exists. Installers select a published Suite version and check member versions and the entry skill in the plan.

## Identify where the workflow stopped

- If a scan or review is pending or the reviewer rejected the version, use the [state reference](./resource-states.html) to find the request, its evidence, and the role that can act.
- If the detail page is readable but installation fails, check the version, access, withdrawal state, and package readiness. For a Suite, also check for restricted members in the plan.
- If the files are present but the Agent cannot find the skill, check the installation directory, selected Agent, and workspace. Use the [quick start](../quickstart.html) to check discovery and execution in the target Agent.

See the [skill lifecycle reference](https://github.com/iflytek/skillhub/blob/main/docs/14-skill-lifecycle.md) and [business flows](https://github.com/iflytek/skillhub/blob/main/docs/05-business-flows.md).
