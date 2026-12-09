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

import java.awt.Component;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.SwingConstants;

/** Measures and paints the exact already-formatted cell text; it never modifies table geometry. */
public final class WrappedCellLabel extends JLabel {
    private boolean wrapping;
    private SimpleRenderer.Diagnostic diagnostic = SimpleRenderer.Diagnostic.NONE;

    public void setWrapping(boolean wrapping) {
        this.wrapping = wrapping;
    }

    boolean isWrapping() {
        return wrapping;
    }

    public static int height(Component renderer, int width, Locale locale) {
        JLabel label = textLabel(renderer);
        if (label == null || label.getText() == null || label.getFont() == null) return 0;
        int indent = renderer instanceof NameCellComponent name ? name.wrappedTextOffset() : 0;
        FontMetrics metrics = label.getFontMetrics(label.getFont());
        int lines = lines(label.getText(), metrics, textWidth(label, width - indent), locale).size();
        if (lines <= 1) return 0;
        Insets insets = label.getInsets();
        Insets outer = renderer instanceof NameCellComponent name ? name.getInsets() : null;
        return lines * metrics.getHeight() + insets.top + insets.bottom
                + (outer == null ? 0 : outer.top + outer.bottom)
                + (renderer instanceof SimpleRenderer simple && simple.getDiagnostic() != SimpleRenderer.Diagnostic.NONE ? 2 : 0);
    }

    public Component configure(Component renderer, boolean wrap, int width, Locale locale) {
        JLabel source = textLabel(renderer);
        if (source == null) return renderer;
        if (renderer instanceof NameCellComponent && source instanceof WrappedCellLabel label) {
            label.setLocale(locale);
            label.setWrapping(wrap);
            return renderer;
        }
        if (!wrap || height(renderer, width, locale) == 0) return renderer;
        setLocale(locale);
        setWrapping(true);
        setText(source.getText());
        setIcon(source.getIcon());
        setIconTextGap(source.getIconTextGap());
        setFont(source.getFont());
        setForeground(source.getForeground());
        setBackground(source.getBackground());
        setOpaque(source.isOpaque());
        setBorder(source.getBorder());
        setHorizontalAlignment(source.getHorizontalAlignment());
        setComponentOrientation(source.getComponentOrientation());
        diagnostic = source instanceof SimpleRenderer simple ? simple.getDiagnostic() : SimpleRenderer.Diagnostic.NONE;
        return this;
    }

    private static JLabel textLabel(Component renderer) {
        if (renderer instanceof NameCellComponent name && name.getTextComponent() instanceof JLabel label)
            return label;
        return renderer instanceof JLabel label ? label : null;
    }

    private static int textWidth(JLabel label, int width) {
        Insets insets = label.getInsets();
        Icon icon = label.getIcon();
        return Math.max(1, width - insets.left - insets.right
                - (icon == null ? 0 : icon.getIconWidth() + label.getIconTextGap()));
    }

    static List<String> lines(String text, FontMetrics metrics, int width, Locale locale) {
        // Excel-style hard breaks are not Project column wrapping. Keep the source value intact.
        String formatted = text.replace('\r', ' ').replace('\n', ' ').strip();
        if (formatted.isEmpty() || metrics.stringWidth(formatted) <= width) return List.of(formatted);
        Locale textLocale = locale == null ? Locale.getDefault() : locale;
        BreakIterator breaks = BreakIterator.getLineInstance(textLocale);
        breaks.setText(formatted);
        boolean cjk = switch (textLocale.getLanguage()) {
            case "ja", "zh", "ko" -> true;
            default -> false;
        };
        List<String> result = new ArrayList<>();
        int start = 0;
        int fitting = 0;
        int end = formatted.length();
        for (int boundary = breaks.next(); boundary != BreakIterator.DONE; boundary = breaks.next()) {
            if (boundary < end && !cjk && !Character.isWhitespace(formatted.codePointBefore(boundary))) continue;
            String candidate = formatted.substring(start, boundary).stripTrailing();
            if (metrics.stringWidth(candidate) <= width && boundary < end) {
                fitting = boundary;
                continue;
            }
            if (metrics.stringWidth(candidate) > width && fitting > start) {
                result.add(formatted.substring(start, fitting).strip());
                start = fitting;
                candidate = formatted.substring(start, boundary).strip();
                if (metrics.stringWidth(candidate) <= width && boundary < end) {
                    fitting = boundary;
                    continue;
                }
            }
            if (!candidate.isBlank()) result.add(candidate.strip());
            start = boundary;
            fitting = boundary;
        }
        return result.isEmpty() ? List.of(formatted) : result;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        if (!wrapping || getText() == null || getFont() == null) {
            super.paintComponent(graphics);
            return;
        }
        FontMetrics metrics = getFontMetrics(getFont());
        int width = textWidth(this, getWidth());
        List<String> lines = lines(getText(), metrics, width, getLocale());
        if (lines.size() <= 1) {
            super.paintComponent(graphics);
            return;
        }
        Insets insets = getInsets();
        Graphics g = graphics.create();
        try {
            if (isOpaque()) {
                g.setColor(getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
            }
            int left = insets.left;
            Icon icon = getIcon();
            if (icon != null) {
                icon.paintIcon(this, g, left, Math.max(insets.top, (getHeight() - icon.getIconHeight()) / 2));
                left += icon.getIconWidth() + getIconTextGap();
            }
            int height = lines.size() * metrics.getHeight();
            int y = Math.max(insets.top, (getHeight() - height) / 2) + metrics.getAscent();
            g.clipRect(left, insets.top, width, Math.max(0, getHeight() - insets.top - insets.bottom));
            g.setFont(getFont());
            g.setColor(getForeground());
            for (String line : lines) {
                int free = Math.max(0, width - metrics.stringWidth(line));
                int x = left + switch (getHorizontalAlignment()) {
                    case SwingConstants.CENTER -> free / 2;
                    case SwingConstants.RIGHT, SwingConstants.TRAILING -> free;
                    default -> 0;
                };
                g.drawString(line, x, y);
                if (diagnostic != SimpleRenderer.Diagnostic.NONE) {
                    g.setColor(SimpleRenderer.diagnosticColor(diagnostic));
                    int underline = Math.min(getHeight() - 2, y + metrics.getDescent() + 1);
                    int span = Math.min(width, metrics.stringWidth(line));
                    for (int i = 0; i + 2 < span; i += 2)
                        g.drawLine(x + i, underline - (i % 4 == 0 ? 0 : 2),
                                x + i + 2, underline - (i % 4 == 0 ? 2 : 0));
                    g.setColor(getForeground());
                }
                y += metrics.getHeight();
            }
        } finally {
            g.dispose();
        }
    }
}
