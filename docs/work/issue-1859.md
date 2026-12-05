# #1859 — `AutoRecoveryStore.discard` / `markOffered` and generation manifests

Status: fixed on `issue-1859-autorecovery-discard` (from `origin/master` @ `6e10eaf4e`;
review follow-up in §4).

## 1. Usage check (issue step 1)

`git grep -nE "discard\(|markOffered\(" -- modules`:

| Caller | Target | Notes |
|---|---|---|
| `AutoRecoveryManager.discard(long)` (L154) | `store.discardGeneration(...)` | The real UI path; `GraphicManager` L4897 / L4961 reach it through `discard(Project)`. |
| `AutoRecoveryManager.discard(Project)` (L150) | — | Delegates to the above. |
| `AutoRecoveryStoreTest` | `store.discard(...)`, `store.markOffered(...)` | The only direct callers. |

**Result:** no production code calls `AutoRecoveryStore.discard(long)` or
`AutoRecoveryStore.markOffered(long)`; both are reached only from tests. So the
issue's step 2 ("if unused, agree on delete vs deprecate") applies, *and* the two
defects are real for anyone who does call them.

Because both methods are public API of a published module and their documented
contract (remove this project's recovery state / mark it presented) is what the
tests rely on, this change **fixes** them rather than deleting them. Deleting a
public method is an API decision for the owner; see §4.

## 2. Defects confirmed

`discard(long)` deleted only `snapshotFile(id, false|true)`, `metadataPath(id)`
and names matching `validSnapshotName(id, name)` — i.e. snapshots. A completed
save publishes as `<id>.<uuid>.recovery.mpo|pod` with a matching
`<id>.<uuid>.recovery.properties` **manifest** and a `<snapshot>.lease`. The
manifest and lease are not snapshots, so both survived. Measured before the fix
(debug harness, not committed):

```
BEFORE: 17.<uuidA>.recovery.mpo / .lease / .properties
        17.<uuidB>.recovery.mpo / .properties
AFTER discard: 17.<uuidA>.recovery.properties
               17.<uuidB>.recovery.properties      <-- orphans
```

`markOffered(long)` read `metadataPath(id)` — the fixed-name manifest — which a
generation publication never writes, so `read()` returned no entry and the
method returned without claiming anything.

The `offered` / `discarded` asymmetry the issue mentions is real but is **not a
defect**: `recordCompletedSnapshot` writes `offered=false`, which
`Entry.shouldOfferRecovery()` reads (L97), while `OfferLease.complete()` writes
`discarded=true`, which `read()` maps back into the same `Entry.offered` field
(L549). They are one flag persisted under a historical key; a test
(`legacyOfferedFlagDoesNotHideUndecidedRecovery`) pins the legacy name. Renaming
would break stored manifests, so the keys stay.

## 3. Fix

`AutoRecoveryStore`:

- `belongsTo(projectId, name)` — true for fixed-name and generation snapshots,
  their manifests, and their leases. Replaces the snapshot-only check.
- `discard(long)` — deletes every file `belongsTo` accepts, but only after the
  generation's lease is free (see §4); returns early when the directory is
  absent (it previously threw on `newDirectoryStream`).
- `generationsOf(projectId)` — the project's published generations, newest
  first, with the fixed-name manifest ordered last so a generation wins.
- `markOffered(long)` — claims the first generation `claimOffered` accepts.

Tests added to `AutoRecoveryStoreTest`:

- `discardRemovesTheGenerationManifestAndLeaseNotOnlyTheFixedNameSnapshot`
- `markOfferedConsumesTheGenerationTheUserWasShownNotTheFixedNameOne`
- `discardKeepsAGenerationAnotherProcessIsPresenting` (added in review, §4)

The first two fail on the unfixed source (verified by stashing the production
file: `29 tests completed, 2 failed`) and pass after.

## 4. Review follow-up: the bulk discard must honour the lease

The first revision deleted every `belongsTo` file without checking the lease.
Every other reclamation path (`discardGeneration`, `cleanupSeries`,
`cleanupOrphanGenerations`) acquires it first, because the lease is what tells
one process that another is presenting that snapshot. The regression test
`discardKeepsAGenerationAnotherProcessIsPresenting` holds an `OfferLease` and
calls `discard`: on the first revision the snapshot and its manifest were
deleted under the presenting process (`expected: <true> but was: <false>`).

`discard` now resolves each artifact to its generation through the manifest
(which names the real snapshot, so a `.mpo` generation is not mistaken for a
`.pod` sibling), probes every lease before deleting anything — a manifest and
its snapshot are two files of the same generation and either may be visited
first — and skips the artifacts of a busy generation. Once the presenting
process releases the lease the next `discard` reclaims them.

The same revision also closes the `OfferLease` that
`discardRemovesTheGenerationManifestAndLeaseNotOnlyTheFixedNameSnapshot` opened.
Leaving it open made the test assert that `discard` reclaims a generation that
is still presented, which is exactly the behaviour §4 removes.

## 5. Owner decision (not taken here)

Both methods have no production caller. Deleting them is still an API decision
for the owner, so they stay — now marked `@Deprecated` with the UI path named in
the javadoc (`tryOffer` / `OfferLease.complete()` for presenting,
`discardGeneration` for discarding), following the compatibility-adapter
precedent in `docs/issue-architecture-decisions.md`.

## 6. Verification

```
.\gradlew.bat :microproject_application:test --console=plain   -> BUILD SUCCESSFUL (70 tests)
git diff --check                                              -> empty
```

`discardKeepsAGenerationAnotherProcessIsPresenting` fails on the first revision
of this PR (`30 tests completed, 1 failed`) and passes with the fix.
