<!-- Copyright (c) 2026 microProject. SPDX-License-Identifier: MIT. -->
# Swing layout measurements (#4153)

Ubuntu 26.04, Temurin 25.0.5.1, UTC, en_US, FlatLaf Light, headless,
100% scale. The default logical SansSerif resolved to DejaVu Sans.
Both classes passed separately, together, in reverse class order and in the
full UI suite. The reverse run used JUnit ClassOrderer.OrderAnnotation
with CellTextPositionTest first. Its XML timestamp preceded the ribbon test.
No tolerance, retries or skips were added.

## What changes the measurements

- With the bundled Noto Sans JP available to fontconfig and a fresh JVM
  font cache, the 12 pt task name moved down one pixel on edit even in
  isolation. The label baseline was 2 + 12 and the text field baseline
  was 1 + 14. Equalizing contrast removed the selection-only width change
  (59 vs 58 pixels), but left the edit movement (4 vs 5 at the top).
  The earlier 5 vs 6 report had the same delta. See [#4164](https://github.com/tetsuji16/microProject/issues/4164)
  for a standalone reproduction with the exact fontconfig and Gradle input.
- FlatLightLaf.setup() preserves explicit UIManager font overrides.
  Simulating a prior theme install with Noto Sans JP 13 pt on the controls
  at width 1584 reproduced 153 → 155 on Report (en) and Resource (ja).
  The panel reserves the maximum height measured so far. A newly visited
  taller tab increases that maximum. The triggering defaults are known,
  but the original preceding test has not been identified.
  [#4166](https://github.com/tetsuji16/microProject/issues/4166) records the input keys.
  A different font alone can change the initial height without a tab-switch failure.

The two product cases still fail under their specified inputs. Keep the
position and height assertions exact. Capture diagnostics on the EDT before
look-and-feel restoration so future failures include the effective settings.
