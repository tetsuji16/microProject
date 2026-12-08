/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.renderer;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Font;
import java.util.List;
import java.util.Locale;

import javax.swing.JLabel;

import org.junit.jupiter.api.Test;

class WrappedCellLabelTest {
    private final JLabel label = new JLabel();

    @Test
    void wrapsBetweenWordsAndTreatsManualBreaksAsSpacesWithoutMutatingSource() {
        String source = "Latin design\nreview check";
        label.setText(source);
        label.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        var metrics = label.getFontMetrics(label.getFont());
        int width = metrics.stringWidth("Latin design");
        assertEquals(List.of("Latin design", "review check"), WrappedCellLabel.lines(source, metrics, width, Locale.ENGLISH));
        assertTrue(WrappedCellLabel.height(label, width, Locale.ENGLISH) > metrics.getHeight());
        assertEquals(source, label.getText());
        assertEquals(0, WrappedCellLabel.height(label, width * 4, Locale.ENGLISH));
    }

    @Test
    void japaneseUsesLineBreaksAndPreservesACompleteGrapheme() {
        String source = "計画確認、家族の👩‍👩‍👧‍👦作業予定";
        label.setFont(new Font(Font.DIALOG, Font.PLAIN, 16));
        var metrics = label.getFontMetrics(label.getFont());
        var lines = WrappedCellLabel.lines(source, metrics, metrics.stringWidth("計画確認"), Locale.JAPANESE);
        assertTrue(lines.size() > 1);
        assertEquals(source, String.join("", lines));
        assertTrue(lines.stream().anyMatch(line -> line.contains("👩‍👩‍👧‍👦")));
    }

    @Test
    void unbreakableEnglishWordIsNotSplit() {
        label.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        var metrics = label.getFontMetrics(label.getFont());
        assertEquals(List.of("ControlPlanWithoutSpaces"), WrappedCellLabel.lines("ControlPlanWithoutSpaces",
                metrics, metrics.stringWidth("Control"), Locale.ENGLISH));
    }
}
