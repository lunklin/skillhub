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
