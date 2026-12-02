# Managed skill submission

An instance can limit initial skill releases in one TEAM to an explicitly configured author, PAT, reviewer and package allowlist. Leaving the property unset keeps the ordinary publication flow.

Set `SKILLHUB_MANAGED_SUBMISSION` to a JSON object in the instance configuration. The following values are examples.

```json
{
  "namespaceId": 42,
  "namespace": "release-team",
  "author": "dedicated-user-id",
  "tokenId": 27,
  "reviewer": "reviewer-user-id",
  "packages": {
    "example-skill": {
      "version": "1.0.0",
      "fingerprint": "sha256:0000000000000000000000000000000000000000000000000000000000000000"
    }
  }
}
```

Provision an active TEAM with empty target coordinates. Use a dedicated account with the sole platform role `USER`, TEAM role `MEMBER` and no automatic publication grant. Bind the database ID of one non-legacy PAT with exactly `skill:submit`. The JSON holds the token ID. Keep the bearer value in the release controller's credential store. Assign an independent reviewer who already has native review permission for the TEAM.

Submit each pinned ZIP to `POST /api/web/skills/{namespace}/publish` with `visibility=NAMESPACE_ONLY`. The configured SHA-256 fingerprint uses the native installed file list, including the paths of all distributable files. Review via the normal human queue after the persisted scan reports `SAFE`. The package becomes resolvable by exact version to authorized members. If a request times out or its coordinate already exists, reconcile by viewing the current version, pending review and audit before proceeding. A duplicate submission does not replace an existing candidate.

Apply the same configuration to every replica with access to the write database. Verify the protected TEAM and account bindings before allowing submission traffic. On incident, revoke the author PAT or stop the release writer and preserve review records. Removing the configuration restores ordinary namespace publication, so keep the protected namespace gated while rolling back. Managed review records still require the managed policy for approval.

## Upgrade a database with the managed V132 migration

Check version `132` in `flyway_schema_history` before changing the image. The normal `classpath:db/migration` location serves databases with `V132__governance_asset_version_relations.sql` (checksum `1457683211`) and new databases. For an existing database with `V132__managed_skill_submission.sql` (checksum `541678036`), set `SPRING_FLYWAY_LOCATIONS=classpath:db/managed-v132` in the server deployment override. The packaged location preserves the original managed V132, applies the same governance relations as `132.1`, and then applies the shared V133 and later migrations. V135 supplies the review marker to databases on the normal path and preserves existing markers on the managed path. Flyway validation remains enabled for both paths.

Keep the existing `SKILLHUB_MANAGED_SUBMISSION` configuration during the upgrade and on every replacement instance. Confirm the deployed image, effective migration location and validated history after startup. To return to the pre-upgrade managed image, restore its previous server configuration and keep the policy. The old image used `classpath:db/migration` for its own managed V132. Rehearse this image rollback on a restored copy with the new schema and preserve a verified database and object-store backup before deployment. The image rollback leaves the new migrations in place.
