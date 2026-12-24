# Issues #1383–#1387 — dialogs before and after the in-tree layout

Issues: #1383, #1384, #1385, #1386, #1387 (parent #1381)
Compared revision: `e3bd9abea`, the first commit of `master` that holds all five changes

## What was compared

| Side | Source |
|---|---|
| after | `e3bd9abea` as merged; 41 classes load `com.microproject.ui.layout.FormLayout` |
| before | the same commit with only the layout imports of 42 files put back to JGoodies Forms 1.9.0; 41 classes load `com.jgoodies.forms.layout.FormLayout`, none the in-tree one |

A throwaway GUI test built every target dialog on the same project, laid it out with `pack()`, and
wrote the position, size and text of every component plus an image. Each tab of a tabbed dialog was
recorded on its own. The network boxes were recorded at seven zoom levels, for display and for editing.

## Result

| Language | Component trees | Images | Trees that differ | Images with a different pixel |
|---|---|---|---|---|
| Japanese | 181 | 181 | 0 | 0 |
| English | 181 | 181 | 0 | 0 |

## Images

Each sheet shows the two sides next to each other. Large dialogs are scaled down; the comparison used
the full-size images. The sheet of #1383 shows the network boxes at zoom 0 only.

| Issue | Japanese | English |
|---|---|---|
| #1383 page setup and view parts | [ja](issue-1383-evidence/1383-ja.png) | [en](issue-1383-evidence/1383-en.png) |
| #1384 assignment, calendar, baseline | [ja](issue-1383-evidence/1384-ja.png) | [en](issue-1383-evidence/1384-en.png) |
| #1385 task, resource, project information | [ja](issue-1383-evidence/1385-ja.png) | [en](issue-1383-evidence/1385-en.png) |
| #1386 find, rename, help | [ja](issue-1383-evidence/1386-ja.png) | [en](issue-1383-evidence/1386-en.png) |
| #1387 dependency, field, column | [ja](issue-1383-evidence/1387-ja.png) | [en](issue-1383-evidence/1387-en.png) |

## Notes

- `InformationDialog`, `FieldDialog`, `TaskAdvancedPanel`, `TaskResourcesPanel` and `TaskTextStylePanel` have
  no window of their own. They were compared inside the dialogs that use them.
- `TabbedNavigation` was compared with its bottom tabs. Its top tabs cannot be built at this revision, because
  the tool bars they show are no longer defined. The bottom panel paints no visible tab on either side, so its
  images are blank and the comparison rests on the component positions. The class has since been removed from `master`.
- The recent-project list of the welcome dialog was emptied before the images were taken.
- The dialogs were drawn from a test, so a list or a menu that needs a click is not shown. Labels such as
  `!AssignmentInformationDialog.title!` were missing translations at that revision and are the same on both sides.
