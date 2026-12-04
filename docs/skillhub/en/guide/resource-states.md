---
description: "Interpret skill, version, review, Bundle, and avatar states to identify the next action."
---

# Skill and review states

On a skill detail page, in the review center, or on a Bundle progress page, first identify the object whose state is shown.

| Object | What to check | Next step |
| --- | --- | --- |
| Skill | `ACTIVE` and `ARCHIVED` describe the skill record. Hidden is a separate governance setting | If installation fails, check both the skill state and the selected version |
| Skill version | `SCANNING` means a scan is in progress. `SCAN_FAILED` means the scan failed to run successfully. `PENDING_REVIEW` means the version awaits a review decision | Read the [scan report](./scanner.html) or check the review request for that version |
| Review task | A version can still be `SCANNING` while its review task is `PENDING`. `APPROVED` records approval of the request | In the [review center](./review.html), identify the request type and check the resulting change |
| Bundle import operation | `WAITING_FOR_MEMBERS` means the import is waiting for members. `SUITE_DRAFT_CREATED` means the Suite draft exists | Check members in the [Bundle import progress](./suite-bundle.html), or continue with Suite publication |
| Avatar candidate | The candidate, machine moderation, and human review have separate states | Check the current candidate and live avatar in [avatars and moderation](./skill-avatars.html) |

## Check publication and installation

Standard public or namespace-only uploads enter scanning and review. A private upload remains `UPLOADED` after the applicable checks. The author can confirm private publication or submit the version for review with the required permission. While a new version awaits review, the previously published version can remain the default distribution candidate.

For a pinned version, check its identifier and files. `PUBLISHED` records publication. Downloads also depend on visibility, skill state, whether the version has been withdrawn, and package readiness. `YANKED` means the version has been withdrawn. Select an available version to install. See [publish and install a version](./release-and-install.html) for the workflow.

See the [skill version status enum](https://github.com/iflytek/skillhub/blob/main/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/skill/SkillVersionStatus.java), [review task status enum](https://github.com/iflytek/skillhub/blob/main/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/review/ReviewTaskStatus.java), and [skill lifecycle reference](https://github.com/iflytek/skillhub/blob/main/docs/14-skill-lifecycle.md).
