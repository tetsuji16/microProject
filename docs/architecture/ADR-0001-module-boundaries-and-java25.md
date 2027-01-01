# ADR-0001: Eight-module boundary and Java 25 baseline

- Status: Accepted
- Date: 2026-09-12

## Context

The repository has accumulated documentation that described an earlier
six-module layout and a Java 21 packaging baseline. The current Gradle build
uses eleven `microproject_*` subprojects, and the root build compiles against the
Java 25 API level. Documentation drift makes dependency-boundary reviews and
release troubleshooting unreliable.

## Decision

`settings.gradle.kts` is the source of truth for the eleven production modules:

1. `microproject_contrib`
2. `microproject_core`
3. `microproject_application`
4. `microproject_ui`
5. `microproject_exchange`
6. `microproject_reports`
7. `microproject_ribbon`
8. `microproject_contracts`
9. `microproject_ccpm`
10. `microproject_gantt_geometry`
11. `microproject_task_commands`

`microproject_ccpm` uses java.base only. microproject_core consumes it for CCPM buffer measurements.

`microproject_gantt_geometry` uses java.base only. microproject_ui consumes it for Milestone selection and link bounds.

`microproject_task_commands` uses java.base and the shared command result contract. microproject_ui consumes it for Task paste eligibility and refusal reasons.

The contracts module has no production dependencies beyond java.base. Core exposes these value types through its API. Keep existing package names for binary compatibility.

`microproject_bootstrap` was removed after this ADR was first accepted; its
startup code lives in `microproject_ui`.

The root `build.gradle.kts` applies a Java toolchain to every subproject and
sets `JavaCompile.options.release` to 25. Java 25 is therefore the minimum
supported compile/API baseline. CI and release workflows use Temurin JDK 25;
newer local JDKs may run Gradle, but code must remain valid for `--release 25`.

The reports and exchange modules remain independent adapters around the core
model. Their prohibited UI/application dependencies are checked by
`verifyArchitectureBoundaries`. Its project-dependency allowlist is a
shrinking ratchet: a module may depend on a subset of its allowlisted modules,
so removing a dependency passes, while adding one that is not allowlisted
fails.

The UI loads exchange providers through core service interfaces at runtime.
Its main compile classpath must exclude exchange, including transitive paths.
Tests that construct exchange fixtures use a separate test dependency.
The UI still compiles against reports for preview models, fonts, printing and
rendering. File operations and document option creation go through application.
The architecture check enforces both classpaths and scans production UI sources.
The packaged import check runs against the installed jars.

## Consequences

- Module additions or renames must update `settings.gradle.kts`, the README,
  and this ADR/architecture documentation together. `verifyArchitectureBoundaries`
  fails when the numbered list above or the README module count differs from
  `settings.gradle.kts`.
- A Java dependency that requires a newer API level is not acceptable without
  an explicit baseline decision and corresponding CI/toolchain update.
- The architecture check remains a lightweight source-boundary guard; it does
  not replace module tests or format round-trip verification.

## Verification

```powershell
.\gradlew.bat verifyArchitectureBoundaries --console=plain
```
