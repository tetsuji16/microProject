# Provenance and license audit

The Phase 0/1 audit separates OpenProj origin, ProjectLibre additions, fork-original work, and third-party code. It is deliberately conservative: an unknown or mixed file is recorded as `REVIEW` until a human compares the OpenProj source, ProjectLibre history, and current implementation at hunk level.

On 2026-10-31 the project owner confirmed the rights position and removed the ProjectLibre/OpenProj copyright notices and CPAL text from the license documents, source and resource headers, and the About dialog copyright string. The generated ledgers in this directory predate that removal.

The planned independent product name is **microProject**. This name applies to the independent product brand only; provenance labels such as OpenProj and ProjectLibre remain in the audit records because they identify source history and licensing obligations.

Run from the repository root:

```powershell
python scripts/license_audit.py
```

Before each release, run `python scripts/license_audit.py --check`. It writes nothing and fails when the ledger misses a tracked file or lists one that is gone. If it fails, run `python scripts/license_audit.py --update-paths` and commit the ledger. The release workflow runs the same check. Pull request CI looks only at `modules/microproject_contrib`, the bundled third-party code: every pull request that adds or removes a file would have to regenerate the ledger, and parallel ones would conflict.

Regenerating keeps the values a person recorded for a file (`first_commit`, `introduced_by`, `license`, `evidence`, `reviewer`, and so on) and refreshes only its hash.

Outputs:

- `license-provenance.csv`: one row per tracked file under `modules/**` and `packaging/**`.
- `license-provenance-summary.md`: disposition counts and required follow-up.

The script uses the repository's initial OpenProj-based commit (`d2fa3c20a`) as a reproducible comparison point. Before making a licensing decision, obtain the official OpenProj 1.4 source archive and record its SHA-256 in the script or an equivalent signed audit record. The generated `KEEP_OPENPROJ` and `REVIEW` values are technical evidence only, not a legal conclusion.
