# Ribbon glyph style

## Shared drawing rules

- Draw vector UI glyphs on an optical 32-unit square, with roughly 3 units of outside clearance (including stroke). Balance occupied area by eye instead of stretching across the box.
- Use approximately 2.8 units for primary strokes (1.4 px at 16 px), rounded line caps and joins, and clear negative space. Prefer two or three features that survive at 16 px to a detailed miniature.
- Use a single approved light-theme ink for normal glyphs. Prefer neutral ink for general tools; use a family ink, e.g. deep teal `#005A57` for analysis, only where it adds consistent meaning. Never rely on red/green alone. The existing IconManager derives dark-theme ink where necessary and handles selected/tinted and disabled states. Do not bake states into the asset or change global theme colors to accommodate one icon.
- Keep silhouettes distinct within each group. Preview the actual 16, 20, and 32 px assets on both ribbon surfaces and verify the original button mapping. Use opaque-ink contrast ≥ 3:1 when enabled. Disabled glyphs intentionally have lower emphasis.
- Retain each size-specific resource used by the ribbon. Keep shared geometry aligned with the unsuffixed asset unless a small-size optical adjustment is visibly necessary.

## First group: CCPM

Settings (sliders), Clear (small dependency shape plus an X), Buffer status (three horizontal indicators in a frame), Network (linked nodes), and Visibility (eye with a slash). Buffer status no longer depends on tiny colored bands for recognition. The project app icon is not part of this change.

[Before/after at actual logical sizes](images/ribbon-ccpm-before-after.png): left = old, right = new. Rendered with IconManager and the ribbon surface colors in a headless Swing matrix (not a Windows screenshot). The last two rows of each theme show the existing tinted and disabled paint paths; the tint is supplied by the preview.

## Ribbon audit and follow-up order

| High-use group | Checks and next step |
| --- | --- |
| File / quick access and Undo/Redo | Existing vectors and distinct common silhouettes. Keep; recheck only on a real state/contrast or clipping report. |
| Task editing and dependencies | Compared the 16/20/32 px variants: Link occupies too little area, Unlink relies on a fine red slash and its dark enabled ink measures 2.33:1 at 32 px, and Respect Links is visibly heavier. Refresh this trio as a group. |
| Gantt / Tracking Gantt / views | Compared Gantt, Tracking Gantt, Calendar, Network, and Timeline at 16/20/32 px. Tracking Gantt, Network, and Timeline have low-contrast dark elements (roughly 2.4–2.6:1); Calendar also remains raster-like. Handle this as a separate coherent family, preserving the axis/bar and tracking distinctions. |
| Gantt/Task formatting | Font and alignment already have a dedicated two-theme contrast suite. Preserve stable shapes; compare remaining mixed outline/illustrative controls at compact width before any group changes. |
| Resource / Timeline / Report | Keep the existing semantic shapes; compare primary resource views, timeline placement and report actions together with their dialog/menu counterparts before selecting a follow-up lane. |
| CCPM | First pass here: five analysis actions share weight and ink, without changing command keys or moving buttons. |
