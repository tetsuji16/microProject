# MPXJ MPP test fixtures

## MPP9 contour fixture

`mpp9timephasedsegments.mpp` is copied from MPXJ commit
[`9b86a4670ae324e67572acec399729ebe1ef3191`](https://github.com/joniles/mpxj/tree/9b86a4670ae324e67572acec399729ebe1ef3191),
file [`junit/data/mpp9timephasedsegments.mpp`](https://github.com/joniles/mpxj/blob/9b86a4670ae324e67572acec399729ebe1ef3191/junit/data/mpp9timephasedsegments.mpp).
MPXJ labels this fixture MPP9 and tests it in
[`TimephasedWorkSegmentTest.testMpp9`](https://github.com/joniles/mpxj/blob/9b86a4670ae324e67572acec399729ebe1ef3191/src/test/java/org/mpxj/junit/TimephasedWorkSegmentTest.java).
The fixture is test data only; its MPP9 format does not establish coverage for
Project 365 or Project 2024.

The independent expected values for Task Sixteen are recorded in that upstream
test: its assignment is hand edited and has 1, 2, 3, 4, 5, 6, 7, 8, 9, and 10
hours on ten successive workdays, totalling 55 hours. The upstream test source
and a read of the fixed MPP identify the assignment as `CONTOURED`.

SHA-256: `B7064B105EA7ECEA1D72A0FE51766EE3A34A663952F9EE105C2A83EF7CA471E5`.

The MPXJ repository publishes this material under LGPL-2.1; the applicable
license text is included as [`LICENSE-LGPL-2.1.txt`](LICENSE-LGPL-2.1.txt).

## Project 2003 MPP8 and Project 2007 MPP12 task-link fixtures

The fixed MPP/MSPDI pairs in [`project2003`](project2003/README.md) and
[`project2007`](project2007/README.md) are from MPXJ tag `v11.5.4`, resolved
to commit [`c75014d0a7e310315ce46c426dc3108dc6e73f09`](https://github.com/joniles/mpxj/commit/c75014d0a7e310315ce46c426dc3108dc6e73f09),
under `junit/data/generated/task-links`. MPXJ's pinned
[`TaskLinksTest`](https://github.com/joniles/mpxj/blob/c75014d0a7e310315ce46c426dc3108dc6e73f09/src/test/java/net/sf/mpxj/junit/task/TaskLinksTest.java)
defines the eight UID pairs, names, relation types, and source lag amounts;
each checked-in MSPDI companion independently records the source workday and
workweek units. The contract test compares those literal expectations after
MPP import and MPO reload. These generated Project 2003/2007 fixtures were
obtained from MPXJ's published corpus; no macro or Project automation was run
to create them here.

Microsoft's [DayType element](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/daytype-element?view=project-client-2016),
[DayWorking element](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/dayworking-element-calendar?view=project-client-2016),
and [WorkingTime element](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/workingtime-element-calendar?view=project-client-2016)
specify the weekday, working-day flag, and time intervals used by the calendar
fixture assertions. These are document-derived format interpretations, not
measurements from a Microsoft Project desktop run.

## Legacy view conversion fixtures

The six files below are unmodified MPXJ test data from
[commit 9b86a4670ae324e67572acec399729ebe1ef3191](https://github.com/joniles/mpxj/tree/9b86a4670ae324e67572acec399729ebe1ef3191/junit/data).
The [LGPL-2.1 license](LICENSE-LGPL-2.1.txt) applies. They cover Gantt
formatting, alternate bar styles, saved filters, boolean expressions,
automatic filters and grouping. The original filenames are retained.

| File | SHA-256 |
|---|---|
| mpp12gantt.mpp | 305CE5621AFBA83A8929F20B12FEF4E67C65B610FD910A32A1C80439C6C96BB1 |
| mpp9barstyle.mpp | E723D9AAC19C2EFEC318BE5ABB464E513BA794B740275F492CD00905899D8A25 |
| mpp9autofilter-from12.mpp | E8BF611CF529D3668DF4277F76A161E04B7DF1CA8572BD1E53B69229A8EA148D |
| mpp9filter.mpp | B38595D83B0006E9F22613F8A79F5788542655FC5C9A81D84D879CE560B13C20 |
| mpp12group.mpp | F2BA8E2F3341367AABA983B5D6673FEAE0E8BC847D4CFF76451906AD097F17BE |
| mpp9filterlogic.mpp | 7C7E8C95751B09F6A3FA0F21504047EA253984EC45CB8BBEFD7C5A0EC5D51DCF |
