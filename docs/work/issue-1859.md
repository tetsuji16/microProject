# #1859 — `AutoRecoveryStore.discard` / `markOffered` and generation manifests

Status: resolved on `issue-1859-autorecovery-discard` (from `origin/master` @
`6e10eaf4e`). Both unused methods are **removed** (§5); the review follow-up is
in §4.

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

The first revision fixed both methods instead of deleting them. The owner then
decided to delete them: the in-repository product has no caller, and
`discardGeneration` / `tryOffer` + `OfferLease.complete()` already cover the
contract. See §5.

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

§5 removes all of the above again together with the two methods.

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

## 5. Both methods deleted (owner decision)

`discard(long)` and `markOffered(long)` are removed, along with every helper that
existed only for them (`belongsTo`, `generationsOf`, `metadataPath(long)`, and
the lease probe `metadataForArtifact` / `isUnleased`). The surviving API is the
one the product uses: `discardGeneration(long, Path)` for reclamation and
`tryOffer(Entry)` / `OfferLease.complete()` / `claimOffered(Entry)` for
presenting.

Tests that pinned the bulk contract now pin the same behaviour on the surviving
API, so no coverage is lost:

| Was | Is |
|---|---|
| `discard(42L)` in `recordsListsAndDiscardsCompletedSnapshot` | `discardGeneration(42L, snapshot)` |
| `discard(42L)` in `unpublishedOrFailedGenerationPreservesPreviousSnapshot` | `discardGeneration(42L, first)` |
| `discard(16L)` in `recordsAndReloadsMpoSnapshotEvenWhenOriginalUsedLegacyExtension` | `discardGeneration(16L, snapshot)` |
| `discardRemovesTheGenerationManifestAndLeaseNotOnlyTheFixedNameSnapshot` | `discardGenerationRemovesItsManifestAndLeaseWithTheSnapshot` |
| `markOfferedConsumesTheGenerationTheUserWasShownNotTheFixedNameOne` | `claimOfferedConsumesTheGenerationTheUserWasShownNotTheFixedNameOne` |
| `offeredRecoveryIsConsumedWithoutDeletingTheCandidate` | `claimOffered(entry)` instead of `markOffered(id)` |

`discardKeepsAGenerationAnotherProcessIsPresenting` (§4) stays, now on
`discardGeneration`, which is the path the lease guard protects.

## 6. Verification

```
.\gradlew.bat :microproject_application:test --console=plain   -> BUILD SUCCESSFUL (70 tests)
git diff --check                                              -> empty
```

`discardKeepsAGenerationAnotherProcessIsPresenting` fails on the first revision
of this PR (`30 tests completed, 1 failed`) and passes with the fix.
