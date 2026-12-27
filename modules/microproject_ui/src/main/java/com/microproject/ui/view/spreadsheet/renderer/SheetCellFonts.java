/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.renderer;

import java.awt.Component;
import java.awt.Font;
import java.util.Locale;

import javax.swing.JComponent;
import javax.swing.JLabel;

import com.microproject.ui.util.FontUtil;
import com.microproject.util.Environment;

/** A sheet's measured and painted text use the same resolved font (#3593). */
public final class SheetCellFonts {
    private static final String SUBSTITUTED = "microproject.sheetJapaneseFontSubstituted";

    private SheetCellFonts() { }

    /** Keep non-English interfaces and other platforms unchanged. */
    public static boolean isEnabled() {
        return Environment.isWindows() && "en".equals(Locale.getDefault().getLanguage());
    }

    static void apply(JComponent component, String displayedText) {
        Font original = component.getFont();
        Font resolved = isEnabled() ? FontUtil.withJapaneseFallback(original, displayedText) : original;
        boolean substituted = original != resolved;
        component.putClientProperty(SUBSTITUTED, substituted ? original : null);
        if (substituted) component.setFont(resolved);
    }

    /** The adapter calls this only after formatting and masking have produced the actual label. */
    static void apply(JComponent component) {
        if (component instanceof JLabel label) apply(label, label.getText());
    }

    /** A reused offline renderer may not have JTable to reset its font before the next value. */
    static void restore(JComponent component) {
        if (component.getClientProperty(SUBSTITUTED) instanceof Font original) {
            component.putClientProperty(SUBSTITUTED, null);
            component.setFont(original);
        }
    }

    /** No height contribution for ordinary cells; explicit Japanese fallback may need more space. */
    public static int substitutedHeight(Component renderer) {
        return renderer instanceof JComponent component
                && component.getClientProperty(SUBSTITUTED) instanceof Font
                ? component.getPreferredSize().height : 0;
    }
}
