# #1859 — `AutoRecoveryStore.discard` / `markOffered` and generation manifests

Status: fixed on `issue-1859-autorecovery-discard` (from `origin/master` @ `6e10eaf4e`).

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
- `discard(long)` — deletes every file `belongsTo` accepts; returns early when
  the directory is absent (it previously threw on `newDirectoryStream`).
- `generationsOf(projectId)` — the project's published generations, newest
  first, with the fixed-name manifest ordered last so a generation wins.
- `markOffered(long)` — claims the first generation `claimOffered` accepts.

Tests added to `AutoRecoveryStoreTest`:

- `discardRemovesTheGenerationManifestAndLeaseNotOnlyTheFixedNameSnapshot`
- `markOfferedConsumesTheGenerationTheUserWasShownNotTheFixedNameOne`

Both fail on the unfixed source (verified by stashing the production file:
`29 tests completed, 2 failed`) and pass after.

## 4. Owner decision (not taken here)

Whether to keep `discard(long)` / `markOffered(long)` as public API when only
tests call them. Removing them would also retire
`offerredRecoveryIsConsumedWithoutDeletingTheCandidate` and the two `discard`
tests in `AutoRecoveryStoreTest`. Filed as a comment question, not a change.

## 5. Verification

```
.\gradlew.bat :microproject_application:test --console=plain   -> BUILD SUCCESSFUL (69 tests)
git diff --check                                              -> empty
```
