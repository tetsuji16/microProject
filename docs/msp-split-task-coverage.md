# Split Task: MPP / MSPDI coverage and limits (#1168)

Scope: microProject keeps a split task through MSPDI exchange only as far as the Microsoft-published
MSPDI task `Stop` / `Resume` elements and the assignment `TimephasedData` element can represent it.
No proprietary extension element is written. Sources:

- Task element: https://learn.microsoft.com/en-us/office-project/xml-data-interchange/task-element
- TimephasedData element (Assignment): https://learn.microsoft.com/en-us/office-project/xml-data-interchange/timephaseddata-element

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
| MPP saved by Microsoft Project (MPP9), tasks split once and twice at 0-100% progress | import, then MSPDI export/import twice and MPO reload | Every segment matches the independent upstream ranges; work, actual work and finish are kept; gaps keep import provenance. The imported timephased work is written back as `TimephasedData`, so started and complete tasks keep their gaps too. | `MpxExportTrackingTest.mpp9SplitTasksMatchIndependentRangesThroughMspdiAndMpoRoundTrips` (`testdata/mpxj/splits9a.mpp`) |
| MPP | export | Not supported. The pinned reader library has no MPP writer, so splits are lost on MPP save. Do not treat MPP as round-trippable for splits. | n/a |

## Limits

- A gap made in microProject (Split Task) is exported only for an unstarted, flat-contour task. A task
  with actual work, a custom contour, a manual schedule mode or a summary/subproject task keeps its
  existing assignment export and loses such gaps. Gaps imported together with their timephased work
  (as from the MPP file above) are written back from that work and are kept.
- The origin of a segment (manual split or resource-levelling split) is not stored in MSPDI; reloaded
  segments are imported segments.
- The real Microsoft Project evidence is an MPP9 (Project 2000-2003 format) file from MPXJ's published
  test corpus, with one- and two-gap splits at 0-100% progress; provenance and hash are in
  `modules/microproject_exchange/testdata/mpxj/README.md`. Files saved by Project 365 or Project 2024
  with multi-gap splits have not been tested. See the work log for #1168 (A3).
