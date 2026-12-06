---
name: tdd-verification-checklist
description: Toon Pilot TDD-first and CI verification checklist adapted from ECC verification principles.
---

# Toon Pilot TDD & Verification Checklist

Apply this verification protocol before marking any pipeline, analytics, SEO, or UI feature complete in **Toon Pilot**.

## 1. Test-First & Evidence Rule
- Write or update pure-JVM unit tests (`app/src/test/java/com/example/`) before declaring a module working.
- Keep unit tests pure JVM (no Robolectric SDK assumptions that break headless CI).
- Verify edge cases explicitly:
  - Missing API keys / missing OAuth tokens / missing server URLs -> honest `BLOCKED` or `Not connected` state.
  - Empty Room tables -> empty state (`No data`), never fabricated sample rows.
  - Zero-view / unmeasured videos -> excluded from instinct scoring.

## 2. Database & Migration Integrity
- Every Room entity change MUST increment `@Database(version = ...)` and provide an explicit non-destructive `Migration(old, new)`.
- Never enable `fallbackToDestructiveMigration()`.
- Verify `MIGRATION_X_Y.startVersion` and `endVersion` in unit tests.

## 3. Build & CI Gates
1. `compile_applet` / `./gradlew assembleDebug` succeeds cleanly.
2. `./gradlew testDebugUnitTest` passes 100% (`0 failures`, `0 errors`, `0 skipped`).
3. Keep `applicationId` (`com.aistudio.ytauto.autopilottwo`) and `ytauto.jks` / `debug.keystore` signing untouched.
4. Report every capability honestly as `IMPLEMENTED`, `TESTED`, `BLOCKED`, or `NOT IMPLEMENTED` with concrete test names as evidence.
