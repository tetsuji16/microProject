/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Dimension;
import java.awt.Font;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class SheetNameGlyphFitTest {
    @Test
    void aOnePixelSmallerRowCanStillPaintEveryGlyph() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel renderer = new JPanel();
            renderer.setLayout(new BoxLayout(renderer, BoxLayout.X_AXIS));
            renderer.setBorder(BorderFactory.createEmptyBorder(2, 3, 2, 3));
            JLabel label = label("ABC");
            renderer.add(label);
            Dimension preferred = renderer.getPreferredSize();
            renderer.setSize(preferred.width + 40, preferred.height - 1);
            renderer.doLayout();
            assertTrue(preferred.height > renderer.getHeight(), "the old preferred-size oracle rejects this row");
            var fit = SheetNameGlyphFit.measure(label, renderer.getSize());
            assertTrue(fit.fits(), fit.toString());
        });
    }

    @Test
    void aGenuinelyClippedGlyphIsRejectedEvenIfTheTextWasNotEllipsized() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JLabel label = label("ABC");
            label.setSize(label.getPreferredSize().width + 20, 1);
            var fit = SheetNameGlyphFit.measure(label, label.getSize());
            assertEquals(fit.originalText(), fit.laidOutText());
            assertFalse(fit.labelView().contains(fit.inkBounds()));
            assertFalse(fit.fits(), fit.toString());
        });
    }

    @Test
    void aTooNarrowLabelCannotPassByPaintingAnEllipsis() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JLabel label = label("Design review");
            label.setSize(8, label.getPreferredSize().height);
            var fit = SheetNameGlyphFit.measure(label, label.getSize());
            assertNotEquals(fit.originalText(), fit.laidOutText());
            assertFalse(fit.fits(), fit.toString());
        });
    }

    private static JLabel label(String text) {
        JLabel label = new JLabel(text);
        label.setFont(new Font(Font.DIALOG, Font.PLAIN, 12));
        label.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 0));
        label.setMaximumSize(new Dimension(Short.MAX_VALUE, Short.MAX_VALUE));
        return label;
    }
}
