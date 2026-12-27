/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.font.TextLayout;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

/** Measures the visible glyphs in the renderer's actual laid-out label, not its requested padding. */
final class SheetNameGlyphFit {
    private SheetNameGlyphFit() {}

    record Result(Rectangle paintArea, Rectangle labelBounds, Rectangle labelView,
            Rectangle layoutTextBounds, Rectangle inkBounds, int baseline, int paintBaseline,
            String originalText, String laidOutText) {
        boolean fits() {
            return baseline >= 0 && baseline == paintBaseline
                && originalText.equals(laidOutText)
                && !inkBounds.isEmpty()
                && paintArea.contains(labelBounds)
                && labelView.contains(inkBounds);
        }
    }

    /** The caller supplies the dimensions actually used to paint the renderer, excluding row margin. */
    static Result measure(JLabel label, Dimension actualPaintSize) {
        if (!SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("measure the real Swing label on the EDT");
        var font = label.getFont();
        var metrics = label.getFontMetrics(font);
        var insets = label.getInsets();
        Rectangle view = new Rectangle(insets.left, insets.top,
            Math.max(0, label.getWidth() - insets.left - insets.right),
            Math.max(0, label.getHeight() - insets.top - insets.bottom));
        Rectangle icon = new Rectangle(), text = new Rectangle();
        // Same layout and clipping/ellipsis operation used by the one-line JLabel renderer.
        String shown = SwingUtilities.layoutCompoundLabel(label, metrics, label.getText(), label.getIcon(),
            label.getVerticalAlignment(), label.getHorizontalAlignment(), label.getVerticalTextPosition(),
            label.getHorizontalTextPosition(), view, icon, text, label.getIconTextGap());
        int baseline = label.getBaseline(label.getWidth(), label.getHeight());
        int paintBaseline = text.y + metrics.getAscent();
        var layout = new TextLayout(label.getText(), font, metrics.getFontRenderContext());
        Rectangle ink = layout.getPixelBounds(metrics.getFontRenderContext(), text.x, paintBaseline);
        return new Result(new Rectangle(actualPaintSize), label.getBounds(), view, text, ink,
            baseline, paintBaseline, label.getText(), shown);
    }
}
