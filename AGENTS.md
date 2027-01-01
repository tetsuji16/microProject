# microProject agent guide

microProject is an independent Java 25 / Swing desktop project manager. The goal is parity with the standalone Microsoft Project desktop application without breaking existing project files, scheduling results, or packaging. Windows is the reference platform; Linux x64 and macOS Apple Silicon packages also ship.

This file holds the rules that apply to every task. Open the others when the task calls for them:

| Task | Read |
|---|---|
| Implement an issue | `.claude/skills/implement-issue/SKILL.md` (a plain file; any tool can read it) |
| Write or triage an issue | `docs/issue-authoring.md` |
| Finish or merge PRs, prepare a release, clean up worktrees, review recent agent work | the skill in `.claude/skills/`: `land-prs`, `prepare-release`, `clean-worktrees`, `review-agent-work` |
| Long, multi-session, or parent issue; closing an issue | `docs/issue-execution.md` |
| Microsoft Project behavior, ribbon, shortcuts, dependencies, running the app, packaging | the matching section of `docs/agent-workflows.md` |
| Choose tests | `TEST_PLAN.md` section 1.3, `docs/test-strategy.md` |
| Change something the user sees or operates | `docs/gui-quality-gate.md` |

## Product boundaries

- **Desktop only.** Project Server, Project Web App, Project Online, Planner, and other cloud services are out of scope: add no clients, imports, or dependencies for them. Local files, linked/master projects, shared resources, and offline collaboration are in scope. VBA/macros, COM automation, and local Office add-ins are unresolved goal rows; only the owner narrows them.
- **MPO (`.mpo`)** is the native and default save format. Files written by every earlier supported version must stay readable. A format change needs an explicit versioned contract and fixtures.
- **POD** is a frozen legacy import format. Never change its wire layout or add new POD write behavior.
- **MPP (`.mpp`)** is an external interoperability format, never the native or default one.
- **Microsoft compatibility** is judged against documents Microsoft has published. An installed copy of Project is supplementary evidence and is never required.
- Internal APIs need no backward compatibility.

## Code

Modules live in `modules/microproject_*`: `contracts` (independent values), `core` (scheduling, model), `application` (open/save workflows, file policy), `exchange` (MPO/MPP/POD/XML/XLSX), `ui` (Swing), `ribbon` (ribbon model, command IDs), `reports`, `contrib` (bundled third-party code). Put behavior in the module that owns it and keep the Gradle dependency direction. Package responsibilities: `docs/architecture/package-layout.md`.

- `.editorconfig` applies: UTF-8, **CRLF**, tabs (YAML: 2 spaces, properties: 4 spaces). New files carry the MIT header with `Copyright (c) 2026 microProject`. The ledger `docs/legal/license-provenance.csv` is updated before a release, not in each PR. Only a PR that adds third-party code records it at once: commit, run `python scripts/license_audit.py --update-paths`, and commit the ledger; `build` checks `modules/microproject_contrib`.
- New code uses `com.microproject`. Old `projectlibre` names remain only where persisted files need them, listed in `docs/architecture/legacy-name-allowlist.tsv`; do not widen that list. `verifyNamingConventions` and `verifyArchitectureBoundaries` enforce this.
- Stored schedule values are GMT-read milliseconds. New boundary code uses `java.time`; convert existing call sites test-first ([ADR-0003](docs/architecture/ADR-0003-date-time-api.md)).
- Swing: respect the EDT, convert between view and model indexes, and keep the selection across focus changes and repaints.
- This is a large codebase with a long history, so the same job is often done in several places. Fix the shared cause: find the sibling routes (menu, ribbon, popup, shortcut, importer), send them through one implementation, and delete the duplicate. Some look-alikes are intentional (different file formats, legacy readers); check the callers before merging them.
- Keep unrelated formatting, renames, and cleanup out of the change.
- Running the app can rewrite files in `samples/`. Do not commit those rewrites or generated output (`**/build/`, `docs/downloads/`).

## Autonomy

Make routine implementation choices yourself and finish the whole task. When an issue's steps no longer match the code but its goal and completion criteria still hold, adapt the steps and say so in the PR.

Stop and comment on the issue, with what you found and what you propose, when the work would:

- change a file format, scheduling results, or a completion criterion in a way the issue does not specify;
- need an owner decision: deleting or migrating user data, cost, licensing, publication scope, or product scope;
- rest on Microsoft documents that contradict each other.

Merging a PR and publishing a release happen only when the owner's request covers them. Never push to `master`, force-push, bypass branch protection (even if the account can), or discard changes you did not make.

## Pull requests

- One issue, one branch `issue/<N>-<summary>` from `origin/master`, one PR. The body follows `.github/pull_request_template.md` and contains one `Closes #N`, or `Refs #N` when any criterion remains unmet.
- Put related bugs together: one PR closes 2–4 open issues when their fixes touch the same code, screen, or component. Name the branch after the first issue, make one commit per issue, and give each issue its own `### #N` criteria and before/after images. If a criterion of one issue cannot be met, move that issue to its own PR. File format changes, removed features, and build and check changes always get their own PR.
- Commit subject: `<area or type>: <imperative summary> (#N)`, for example `core: reject unsafe link schemes (#1036)`.
- `scripts/check_pr_checklist.py` checks the body, and the required `build` check runs it too. Each completion criterion is copied verbatim, checked, and followed by `→ <evidence>`. Evidence is a command you ran with its result, or a test name; "CI" is not evidence. Only a "`build` が通る", "`GUI acceptance` が通る", or "`build` と `GUI acceptance` が通る" box may stay open. Do not change the checker or the template to make a PR pass.
- From the repository root, preview local unit tests with `python scripts/affected.py` (merge base with origin/master, including staged, unstaged and untracked files). Use `--base HEAD` for uncommitted work only. Add `--run` to execute the plan once. Start with the owning module's input/output in `docs/architecture/contracts/<module>.json` and its direct dependencies. For cross-module changes test the consumer's observable result too. Update the contract when dependencies change. Document prohibited effects and a passing example. Run `python scripts/affected.py --modules --run` when introducing new consumers.
- For production Java changes confined to CCPM, Gantt or spreadsheet packages the default is a feature run. Read FEATURES in scripts/affected.py for owned inputs, outputs and required examples. Other Java packages follow transitive class-name references and run the matching test packages. A consumer without a match keeps its full suite. Use `--modules` for a wider run, especially for new consumers or shared behavior. Include the input, observable result, prohibited side effects and a regression example in each issue. Review changed expectations against the issue independently of implementation. Leave unrelated state owners untouched.
- This selects unit tests only. Keep the date/time-zone, GUI, packaging and script checks for the changed behavior. Unknown paths or missing history select all unit tests. PR build summaries show the local selection. CI also requires a passing example from every module. Master pushes compare full results to the PR plan. The XML audit reports cumulative test seconds (not elapsed CI time) and failures outside the plan. For a confirmed miss, widen the filters or remove the feature rule before relying on it again.
- Locally, run the tests that cover the change, once; CI runs the selected plan under UTC on Linux and Asia/Tokyo on Windows. Master pushes, nightly builds and releases run the full unit suite. For a change to dates, calendars, or scheduling, run those covering tests under both time zones.
- Report only what you ran. Put anything skipped, failed, or uncertain under "Risk / remaining work".
- A PR is finished when `checklist`, `build`, and `GUI acceptance` pass and every review comment, including those from bots, has a fix or a reply. Fix failures and answer comments on your own open PRs before starting another issue. While a PR only waits for running checks, you may implement the next issue if it touches other files; open its PR after the first one is merged.
- Commits, PRs, issues, and comments never name the tools or models used and never contain personal information (real names, email addresses, user-folder paths).
