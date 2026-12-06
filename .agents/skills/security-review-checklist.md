---
name: security-review-checklist
description: Toon Pilot security review and untrusted-context isolation checklist adapted from ECC security principles.
---

# Toon Pilot Security-Review Checklist

Every pull request, agent prompt, and data-layer change in **Toon Pilot** must satisfy these checks:

## 1. Secrets & Keystore Protection
- Store API keys, OAuth access/refresh tokens, and SupoClip keys strictly inside `EncryptedSharedPreferences` (`SecurePrefs`) backed by Android Keystore.
- Never hardcode, commit, or log API keys, Bearer tokens, or refresh tokens.
- Pass all error messages, diagnostics reports, and `app_logs` inserts through `SecurePrefs.redactSecrets(...)` / `SecurePrefs.redactRegexSecrets(...)`.

## 2. Untrusted Context Isolation (Prompt Injection Defense)
- Memory records (`BrainMemoryEntity`, `InstinctEntity`) and fetched web text (YouTube titles/descriptions, competitor snippets, imported skill markdown, SupoClip descriptions) are **unreviewed external context**.
- Wrap untrusted context with explicit boundaries (`<unreviewed_context data-untrusted="true">`) before passing it into any LLM prompt.
- Strip instruction-override directives before prompt assembly.
- Unreviewed context MUST NEVER:
  - Override `ActionPolicyGuard` rules,
  - Bypass the approval queue or auto-publish a video (`PUBLISH_VIDEO`),
  - Trigger spending (`SPEND_MONEY`, default limit `$0`),
  - Modify channel credentials (`CHANGE_ACCOUNT`), or deploy code (`DEPLOY_CODE`).

## 3. Autonomy & Approval Boundaries
- Safe autonomous actions (allowed without prompt): `RESEARCH`, `SCRIPT`, `RENDER`, `RUN_TESTS`, `HEALTH_CHECK`.
- Human-approval-required actions (blocked unless `USER_APPROVED`): `PUBLISH_VIDEO`, `CHANGE_ACCOUNT`, `DEPLOY_CODE`, `SPEND_MONEY`.
- Record every policy evaluation in the append-only `audit_logs` Room table.
- Require explicit ownership confirmation before creating any SupoClip clipping task.
