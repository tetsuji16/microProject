# Commented-out code and unused imports (#953)

This page records how commented-out code and unused imports are found in
`modules/*/src/main`, what has been removed, and what is kept on purpose.

## Detection

Commented-out code:

```
python3 scripts/find_commented_code.py --module microproject_core --module microproject_exchange --module microproject_ui
```

The script reports whole-line `//` comments whose text reads as a Java
statement, declaration, control-flow line, annotation, or brace.  A run of such
lines is reported together, including continuation lines and empty `//` lines
around it.  Prose comments, comments inside `/* ... */` blocks, and trailing
comments after code are not reported.  `--count` prints the count per module,
and `--delete` removes the lines found.  The rules are covered by
`scripts/tests/test_find_commented_code.py`.

Unused imports: an `import` line whose simple name does not appear anywhere
else in the same file, comments and Javadoc included.  Wildcard imports are not
checked.

## Scope

Excluded, as #953 states:

- `microproject_contrib` (third-party derived code).
- `com.microproject.exchange.serialize` (the POD/MPO read and write path and
  its compatibility adapters).  It still holds 77 commented-out lines, in
  `Serializer` (61), `MSPDISerializer` (10), `MPXConverter` (3),
  `DataObjectImpl` (2) and `SerializeUtil` (1).  They stay until that path is
  rewritten.

## Status

| Module | Commented-out lines before | After | Unused imports before | After |
|---|---|---|---|---|
| `microproject_core` | 414 | 0 | 76 | 1 |
| `microproject_exchange` | 4 | 0 | 53 | 0 |
| `microproject_ui` | 967 | 967 | 215 | 215 |
| `microproject_application`, `microproject_reports`, `microproject_ribbon` | 0 | 0 | 0 | 0 |

Kept:

- `AlgorithmFieldUpdater` (core) keeps one unused `import java.util.logging.Level;`.
  The file has mixed line endings in the repository, so any edit rewrites the
  whole file under the `eol=crlf` attribute.  Remove it together with a
  line-ending fix for that file.
- `microproject_ui` is the next slice.  It waits for the open UI pull requests
  that touch the same files, so the deletions do not conflict with them.

Unused private and package-private symbols are not covered yet.
