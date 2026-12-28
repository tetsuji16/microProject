# Rollback capture in a 10,000-row plan (#3413)

The project-wide capture stays in place. An edit may change scheduling state on other tasks, node and link lists, drawings, history and calendars used by other documents. Snapshotting only the visibly edited rows is not equivalent: as a negative control, routing structural commands through the existing target-limited capture with an empty target list (which **still** snapshots scheduling state and calculation generations) failed 49/68 CommandRollbackTest cases. Failures included adding a row or link, failed Undo and edits followed by a failure. The unmodified implementation passed 68/68. A narrower structural protocol would need explicit ownership of every write and nested callback, with rollback receipts for publication/history failures, before replacing this fallback.

Experimental prototype: reduce allocation **without changing which objects are followed**. Copy reference arrays straight into snapshot storage and append ordered map key/value pairs directly. Collection capture still takes the original toArray snapshot, including when a collection appears empty. Map size is a capacity hint, not a limit; the buffer is checked for every visited pair. The focused tests mutate aliased reference arrays, a map with null and ordered keys, and an initially empty list; restore must recover the same objects, order and contents. Another deterministic test models growth between a synchronized map's size and forEach calls, exercising more than the initial buffer capacity. It passes the original capture, fails the initial direct-write prototype with an array bounds exception, and passes the corrected candidate. No change to the mutation barrier, exception recovery, or task/assignment Undo entry in the prototype. **Do not ship this prototype:** the measurements below did not establish a latency improvement. The product remains unchanged.

## Measurement

[All 48 samples](structural-rollback-samples.csv) from four independent JVMs in baseline/candidate/candidate/baseline order. Four rounds per JVM, each on a freshly populated/initialized project; exclude each JVM's first round from summary (six samples/operation/revision). Linux, Temurin 25.0.5.1, max heap 1500 MiB, headless. Exact measured base a355c1df4e2399288c174747c8dff388041eb668. The core and both regression suites were recompiled on this revision; the experiment is saved as an optional [patch](structural-rollback-experiment.patch.b64), not applied to the product. EN/UTC and JA/JST passed 72/72 each when the prototype and its tests were temporarily applied.

10,000 named eight-hour tasks, 5,000 predecessors and 5,000 successors in a sparse two-layer DAG with four distinct finish-to-start links per predecessor. Seed assembly is excluded. Before every measured sequence the harness checks the number of actual tasks/links (excluding scheduler sentinels). After measuring link creation and Undo it checks both link endpoints; the insertion uses the task-table model's newNode entry and verifies row position/count. This is a model-path measurement, not a measurement of Swing painting, Windows or Microsoft Project. It does not cover a deep dependency chain or a multi-document graph.

| Operation | Baseline capture / other ms | Candidate capture / other ms | Median bytes allocated during capture (before → after) |
| --- | ---: | ---: | ---: |
| Insert first table row | 318.2 / 5.0 | 401.7 / 4.1 | 38,329,856 → 36,886,968 |
| Add link | 384.1 / 48.2 | 451.7 / 48.3 | 38,199,448 → 36,756,532 |
| Undo that link | 330.5 / 45.4 | 345.4 / 59.7 | 38,199,408 → 36,756,536 |

Each capture allocates about 1.44 MB less (~3.8%). Bytes are the caller thread's allocations while inside capture, not heap retained or peak RSS. Times are independent medians; do not sum them to estimate median total. Capture medians were higher in this run, and shared-machine load, JIT and GC affect both phases (including other work, although its code was unchanged). The measurements establish lower allocation, not a latency improvement. Full-project capture remains noticeable; use the raw samples and repeat on a controlled machine to determine whether latency changes consistently before tuning further.

## Repeat with an explicit capacity guard

A second experiment used the same prototype except for an explicit guard before reserve(2), so the usual no-growth path avoids the method call. JDK 25, identical project shape and base. [All 48 samples](structural-rollback-guard-samples.csv) from four independent JVMs in candidate/baseline/baseline/candidate order, first round excluded per JVM. The regression suites again passed 72/72.

| Operation | Baseline capture / other ms | Guard prototype capture / other ms | Median bytes allocated during capture (before → after) |
| --- | ---: | ---: | ---: |
| Insert first table row | 334.9 / 3.3 | 328.5 / 2.9 | 38,329,984 → 36,886,964 |
| Add link | 335.5 / 42.3 | 344.6 / 45.3 | 38,199,456 → 36,756,528 |
| Undo that link | 357.4 / 41.6 | 320.4 / 53.8 | 38,199,440 → 36,756,520 |

The lower allocations repeat, but capture-time ranges overlap for all operations; total link latency remains higher in the guard prototype. Neither experiment reliably improves latency. For this issue retain full capture and the shipping implementation. The probes and both raw datasets remain available to guide future targeted changes; do not equate lower allocations with lower user-visible latency.

## Reproduce

Use JDK 25 and Python 3. With the repository's dependencies available, on a POSIX shell:

```sh
CP=$(./gradlew -q -I scripts/performance/core-runtime.init.gradle :microproject_core:printRollbackProfileClasspath | tail -1)
python3 scripts/performance/profile_structural_rollback.py --jdk "$JAVA_HOME" --classpath "$CP"
./gradlew :microproject_core:test --tests '*CommandRollbackTest' --tests '*ModelMementoTest'
```

The commands above measure the unchanged product. To temporarily reproduce the first experimental implementation in a scratch checkout of the exact base, decode and apply the experiment patch, then rebuild the core classpath and run the same probe and regression tests. Do not apply it to a shipping branch.

```sh
base64 -d docs/performance/structural-rollback-experiment.patch.b64 > /tmp/structural-rollback-experiment.patch
git apply /tmp/structural-rollback-experiment.patch
```

For the explicit-guard repeat, replace the per-pair `reserve(2);` inside `appendState` in ModelMemento with `if (valueCount > values.length - 2) reserve(2);`, rebuild, and repeat.

For the negative control of narrowing capture, use a separate disposable checkout: change the full capture branch's `if (targets.isEmpty())` to `if (targets.isEmpty() && Boolean.getBoolean("keep.full"))` in CommandRollback, leave that property unset, and run CommandRollbackTest. This deliberately incorrect implementation is not a proposed change.

The driver compiles a temporary CommandRollback copy against the corresponding core binary, times its original capture body, and deletes the temporary classes. No instrumentation is linked into the application. Each operation must contain exactly one capture; a changed command boundary fails the probe rather than producing misleading timings.
