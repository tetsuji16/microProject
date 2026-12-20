# Split Task: MPP / MSPDI coverage and limits (#1168)

Scope: microProject keeps a split task through MSPDI exchange only as far as the Microsoft-published
MSPDI task `Stop` / `Resume` elements and the assignment `TimephasedData` element can represent it.
No proprietary extension element is written. Sources:

- Task element: https://learn.microsoft.com/en-us/office-project/xml-data-interchange/task-element
- TimephasedData element (Assignment): https://learn.microsoft.com/en-us/office-project/xml-data-interchange/timephaseddata-element-assignment

The task `Stop` / `Resume` pair describes one interruption of actual progress. It cannot describe
several gaps. Every segment of a multi-segment split is therefore carried by assignment `TimephasedData`
rows, which hold the working periods between the gaps.

## Matrix

| Path | Direction | Result | Evidence |
|---|---|---|---|
| MSPDI, split task with or without named workers, two gaps | export, then import | Segment start/finish, task finish, work and per-worker work are kept over two saves. An unstaffed task is exported on its unassigned row. | `MspdiSplitRoundTripTest` |
| MSPDI, three gaps | export, then import | Four working segments are kept over two saves. | `MspdiSplitRoundTripTest.threeGapTaskKeepsFourSegmentsOverTwoXmlSaves` |
| MSPDI, `Stop`/`Resume` plus `TimephasedData` | import | `TimephasedData` decides the segments; the single pair does not change them. | `taskLevelStopResumeDoesNotOverrideTimephasedSegments` |
| MSPDI, `Stop`/`Resume` only | import | No split segment is created (documented limit). | `stopResumeWithoutTimephasedDataIsNotConvertedToASplit` |
| MSPDI import of segments | import | Segments are marked as imported, not as manually made splits. | `assertSameSplit` |
| MPP | import | Work ranges exposed by the reader (`getWorkSplits`) become imported segments (`MpxTaskConverter.importWorkSplits`). Import only. | `MpxExportTrackingTest` (two-gap import, union across assignments) |
| MPP | export | Not supported. The pinned reader library has no MPP writer, so splits are lost on MPP save. Do not treat MPP as round-trippable for splits. | n/a |

## Limits

- A gap is exported only for an unstarted, flat-contour task. A task with actual work, a custom contour,
  a manual schedule mode or a summary/subproject task keeps its existing assignment export and loses the gaps.
- The origin of a segment (manual split or resource-levelling split) is not stored in MSPDI; reloaded
  segments are imported segments.
- A real Microsoft Project file with a hand-made multi-gap split has not been used; the Project 2019
  fixtures cover one Stop/Resume pair and 50% progress only. See the work log for #1168 (A3).
