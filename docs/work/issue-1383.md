# Issues #1383–#1387 — dialogs before and after the in-tree layout

Issues: #1383, #1384, #1385, #1386, #1387 (parent #1381)
Compared revisions: `0d69729f5` (`master` on 2026-12-24, shown in the images) and `e3bd9abea` (the first commit that holds all five changes)

## What was compared

| Side | Source |
|---|---|
| after | the revision as it is; its dialogs load `com.microproject.ui.layout.FormLayout` |
| before | the same revision with only the layout imports put back to JGoodies Forms 1.9.0; its dialogs load `com.jgoodies.forms.layout.FormLayout`, none the in-tree one |

A throwaway GUI test built every target dialog on the same project, laid it out with `pack()`, and
wrote the position, size and text of every component plus an image. Each tab of a tabbed dialog was
recorded on its own. The network boxes were recorded at seven zoom levels, for display and for editing.

## Result

| Revision | Language | Component trees | Images | Trees that differ | Images with a different pixel |
|---|---|---|---|---|---|
| `0d69729f5` | Japanese | 178 | 178 | 0 | 0 |
| `0d69729f5` | English | 178 | 178 | 0 | 0 |
| `e3bd9abea` | Japanese | 181 | 181 | 0 | 0 |
| `e3bd9abea` | English | 181 | 181 | 0 | 0 |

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
- `TabbedNavigation` has been removed from `master`, so it is not in the images. At `e3bd9abea` its bottom
  panel was the same on both sides (3 of the 181). Its top tabs could not be built there, because the tool
  bars they show were no longer defined.
- `LicenseDialog` lays itself out differently since then, so its images show the current dialog on both
  sides. At `e3bd9abea` it was compared with the layout it used then.
- The recent-project list of the welcome dialog was emptied before the images were taken.
- The dialogs were drawn from a test, so a list or a menu that needs a click is not shown. Labels between
  exclamation marks come from the made-up names of the test.
