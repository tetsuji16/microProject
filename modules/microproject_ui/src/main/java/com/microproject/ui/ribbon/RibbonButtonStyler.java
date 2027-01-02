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
package com.microproject.ui.ribbon;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.util.ArrayList;
import java.util.List;
import java.util.MissingResourceException;

import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.SwingConstants;

import com.microproject.ui.view.IconManager;
import com.microproject.ribbon.RibbonTheme;

final class RibbonButtonStyler {
	private final RibbonTheme theme;
	RibbonButtonStyler() { this(new FlatLafRibbonTheme()); }
	RibbonButtonStyler(RibbonTheme theme) { this.theme = java.util.Objects.requireNonNull(theme); }
	static final String SIZE_PROPERTY = "MicroProject.ribbonButtonSize";
	static final String ICON_KEY_PROPERTY = "MicroProject.ribbonIconKey";
	private static final int LARGE_ICON_SIZE = 32;
	private static final int MEDIUM_ICON_SIZE = 20;
	private static final int SMALL_ICON_SIZE = 16;
	private static final int LARGE_TEXT_WIDTH = 80;
	// Includes the Office command border and Swing button margins as well as
	// breathing room around the label. Measuring text alone caused the UI delegate
	// to replace the last Japanese glyphs with an ellipsis.
	private static final int LARGE_HORIZONTAL_PADDING = 18;
	private static final int INLINE_HORIZONTAL_PADDING = 10;
	private static final int INLINE_ICON_TEXT_GAP = 4;
	private static final int LARGE_ICON_TEXT_GAP = 4;
	private static final int LARGE_LONG_LABEL_WIDTH = 92;
	static final int SPLIT_BUTTON_EXTRA_WIDTH = 18;

	AbstractButton styleActionButton(AbstractButton button, boolean large) {
		return styleActionButton(button, large ? "large" : "small");
	}

	AbstractButton styleActionButton(AbstractButton button, String size) {
		if ("large".equals(size)) {
			RibbonButtonMetrics metrics = RibbonButtonMetrics.large(button, theme);
			theme.styleLargeButton(button);
			button.setFont(theme.buttonFont());
			button.setText(metrics.displayText());
			applyRibbonIcon(button, LARGE_ICON_SIZE);
			button.setHorizontalTextPosition(SwingConstants.CENTER);
			button.setVerticalTextPosition(SwingConstants.BOTTOM);
			button.setIconTextGap(LARGE_ICON_TEXT_GAP);
			button.setAlignmentX(Component.CENTER_ALIGNMENT);
			button.putClientProperty(SIZE_PROPERTY, "large");
			applyButtonSize(button, metrics);
		} else if ("medium".equals(size)) {
			RibbonButtonMetrics metrics = RibbonButtonMetrics.inline(button, theme.inlineButtonMediumMinWidth(), theme.inlineButtonHeight(), MEDIUM_ICON_SIZE, theme);
			theme.styleSmallButton(button);
			button.setFont(theme.buttonFont());
			button.setText(metrics.displayText());
			applyRibbonIcon(button, MEDIUM_ICON_SIZE);
			button.setHorizontalAlignment(SwingConstants.LEFT);
			button.setHorizontalTextPosition(SwingConstants.RIGHT);
			button.setVerticalTextPosition(SwingConstants.CENTER);
			button.setIconTextGap(INLINE_ICON_TEXT_GAP);
			button.putClientProperty(SIZE_PROPERTY, "medium");
			applyButtonSize(button, metrics);
		} else {
			RibbonButtonMetrics metrics = RibbonButtonMetrics.inline(button, theme.inlineButtonSmallMinWidth(), theme.inlineButtonHeight(), SMALL_ICON_SIZE, theme);
			theme.styleSmallButton(button);
			button.setFont(theme.buttonFont());
			button.setText(metrics.displayText());
			applyRibbonIcon(button, SMALL_ICON_SIZE);
			button.setHorizontalAlignment(SwingConstants.LEFT);
			button.setHorizontalTextPosition(SwingConstants.RIGHT);
			button.setVerticalTextPosition(SwingConstants.CENTER);
			button.setIconTextGap(INLINE_ICON_TEXT_GAP);
			button.putClientProperty(SIZE_PROPERTY, "small");
			applyButtonSize(button, metrics);
		}
		// A dynamic menu is a disclosure, not a command button: keyboard users must
		// be able to open it and resume navigation from its live opener after Escape.
		if (button.getClientProperty(RibbonControlPopups.CONTROL_KIND_PROPERTY)
				== com.microproject.ribbon.RibbonControlKind.MENU
				&& button.getClientProperty(RibbonControlPopups.POPUP_PROPERTY) instanceof javax.swing.JPopupMenu menu
				&& menu.getClientProperty(RibbonControlPopups.ENTRIES_REFRESH_PROPERTY) instanceof Runnable) {
			button.setFocusable(true);
			button.setFocusPainted(true);
		}
		return button;
	}

	/** Same measurements as the displayed controls, without creating or registering commands. */
	int largeLabelHeight(String text, String commandId) {
		return RibbonButtonMetrics.large(text, commandId, 0, theme).preferredSize().height;
	}

	int mediumRowHeight() {
		return RibbonButtonMetrics.inlineHeight(new JLabel().getFontMetrics(theme.buttonFont()),
			theme.inlineButtonHeight(), MEDIUM_ICON_SIZE, theme);
	}

	private void applyButtonSize(AbstractButton button, RibbonButtonMetrics metrics) {
		Dimension sizeValue = metrics.preferredSize();
		button.setMinimumSize(sizeValue);
		button.setPreferredSize(sizeValue);
	}

	void applyRibbonIcon(AbstractButton button, int iconSize) {
		if (button == null) {
			return;
		}
		if (button.getClientProperty(RibbonControlPopups.CONTROL_KIND_PROPERTY) == com.microproject.ribbon.RibbonControlKind.CHECK_BOX) {
			// A check box is a small-row control: the glyph keeps the 16 px row height at every size.
			Icon checkBox = new RibbonCheckBoxIcon(SMALL_ICON_SIZE);
			button.setIcon(checkBox);
			button.setSelectedIcon(checkBox);
			button.setRolloverIcon(checkBox);
			button.setDisabledIcon(checkBox);
			return;
		}
		Icon ribbonIcon = null;
		try {
			Object iconKeyProperty = button.getClientProperty(ICON_KEY_PROPERTY);
			if (iconKeyProperty instanceof String iconKey && !iconKey.isBlank()) {
				// Preserve the semantic colour drawn by our SVG assets.  State variants
				// are tinted separately below; tinting the normal state made every
				// command look like a disabled monochrome glyph.
				ribbonIcon = IconManager.getRibbonIcon(iconKey, iconSize, iconSize);
			}
		} catch (MissingResourceException ex) {
			ribbonIcon = null;
		}
		if (ribbonIcon == null) {
			ribbonIcon = button.getIcon();
		}
		if (ribbonIcon != null) {
			button.setIcon(ribbonIcon);
			String iconKey = (String) button.getClientProperty(ICON_KEY_PROPERTY);
			Icon disabledIcon = IconManager.getRibbonIconDisabled(iconKey, iconSize, iconSize);
			// Keep the source icon for rollover and selection.  Replacing it with a
			// separately rasterized/tinted SVG can produce a fully transparent icon
			// with some FlatLaf/SVG rendering combinations, making the command appear
			// to disappear exactly when the pointer enters it.  The button border and
			// background already provide the hover/selected affordance.
			button.setRolloverIcon(ribbonIcon);
			button.setSelectedIcon(ribbonIcon);
			button.setDisabledIcon(disabledIcon == null ? ribbonIcon : disabledIcon);
		}
	}

	/**
	 * Keeps a large button's name on one line when the button is wide enough for it, as the Backstage
	 * cards are; the ribbon's narrow width is used otherwise.
	 */
	void unwrapWhenFits(AbstractButton button, String label, int availableWidth) {
		String plainText = toPlainButtonText(label);
		if (button.getFontMetrics(button.getFont()).stringWidth(plainText) <= availableWidth) {
			button.setText(plainText);
		}
	}

	private String toLargeButtonText(String text) {
		String plainText = toPlainButtonText(text);
		List<String> lines = splitLargeButtonLines(plainText);
		if (lines.size() <= 1) {
			return plainText;
		}
		return "<html><center>" + String.join("<br>", lines) + "</center></html>";
	}

	private List<String> splitLargeButtonLines(String text) {
		if (text == null || text.isBlank()) {
			return List.of("");
		}
		String normalized = text.trim();
		String[] words = normalized.split("\\s+", -1);
		FontMetrics metrics = new JLabel().getFontMetrics(theme.buttonFont());
		int maxLineWidth = LARGE_TEXT_WIDTH;
		if (words.length <= 1) {
			return wrapToken(normalized, metrics, maxLineWidth);
		}
		String firstLine = "";
		String secondLine = "";
		for (String word : words) {
			if (!secondLine.isEmpty()) {
				secondLine += " " + word;
				continue;
			}
			String candidate = firstLine.isEmpty() ? word : firstLine + " " + word;
			if (metrics.stringWidth(candidate) <= maxLineWidth || firstLine.isEmpty()) {
				firstLine = candidate;
			} else {
				secondLine = secondLine.isEmpty() ? word : secondLine + " " + word;
			}
		}
		if (secondLine.isEmpty()) {
			return List.of(firstLine);
		}
		return List.of(firstLine, secondLine);
	}

	/**
	 * Splits a label without spaces, such as a Japanese name, between words: the two lines that make
	 * the narrowest button, each at least two characters. A name with no such place stays on one line.
	 */
	private List<String> wrapToken(String text, FontMetrics metrics, int maxLineWidth) {
		if (metrics.stringWidth(text) <= maxLineWidth) {
			return List.of(text);
		}
		List<String> best = List.of(text);
		int bestWidth = Integer.MAX_VALUE;
		for (int index = 2; index <= text.length() - 2; index++) {
			if (!startsWord(text.charAt(index - 1), text.charAt(index))) {
				continue;
			}
			String first = text.substring(0, index);
			String second = text.substring(index);
			int width = Math.max(metrics.stringWidth(first), metrics.stringWidth(second));
			if (width < bestWidth) {
				bestWidth = width;
				best = List.of(first, second);
			}
		}
		return best;
	}

	/** A change to kanji, katakana or Latin text, or an opening bracket. Kana endings and particles stay. */
	private static boolean startsWord(char previous, char next) {
		if (next == '(' || next == '\uFF08') {
			return true;
		}
		Script before = Script.of(previous);
		Script after = Script.of(next);
		return before != Script.OTHER && after != Script.OTHER && after != Script.HIRAGANA && before != after;
	}

	private enum Script {
		HIRAGANA, KATAKANA, KANJI, ALPHANUMERIC, OTHER;

		static Script of(char value) {
			// The long vowel mark belongs to no script of its own.
			if (value == '\u30FC') {
				return KATAKANA;
			}
			Character.UnicodeScript script = Character.UnicodeScript.of(value);
			if (script == Character.UnicodeScript.HIRAGANA) {
				return HIRAGANA;
			}
			if (script == Character.UnicodeScript.KATAKANA) {
				return KATAKANA;
			}
			if (script == Character.UnicodeScript.HAN) {
				return KANJI;
			}
			return Character.isLetterOrDigit(value) ? ALPHANUMERIC : OTHER;
		}
	}

	private String toPlainButtonText(String text) {
		if (text == null) {
			return "";
		}
		return text.replaceAll("<[^>]+>", "").replace("&nbsp;", " ").trim();
	}

	private static final class RibbonButtonMetrics {
		private final String displayText;
		private final Dimension preferredSize;

		private RibbonButtonMetrics(String displayText, Dimension preferredSize) {
			this.displayText = displayText;
			this.preferredSize = preferredSize;
		}

		static RibbonButtonMetrics large(AbstractButton button, RibbonTheme theme) {
			return large(button.getText(), button.getActionCommand(), splitButtonExtraWidth(button), theme);
		}

		static RibbonButtonMetrics large(String text, String commandId, int splitExtraWidth, RibbonTheme theme) {
			RibbonButtonStyler styler = new RibbonButtonStyler(theme);
			String plainText = text == null ? "" : text;
			// Recent Projects is a single Japanese phrase. Splitting it by glyphs
			// makes the command look broken, and its measured width is known, so let
			// the ribbon allocate the width required for one line.
			boolean keepSingleLine = "RibbonRecentProjects".equals(commandId);
			String displayText = keepSingleLine ? plainText : styler.toLargeButtonText(plainText);
			JLabel probe = new JLabel(displayText);
			probe.setFont(theme.buttonFont());
			Dimension textSize = probe.getPreferredSize();
			int longLabelMinWidth = keepSingleLine ? textSize.width + LARGE_HORIZONTAL_PADDING
				: plainText.length() >= 7 ? LARGE_LONG_LABEL_WIDTH : theme.largeButtonMinWidth();
			int preferredWidth = Math.max(
				longLabelMinWidth,
				Math.max(LARGE_ICON_SIZE + LARGE_HORIZONTAL_PADDING, textSize.width + LARGE_HORIZONTAL_PADDING))
				+ splitExtraWidth;
			int preferredHeight = Math.max(
				theme.largeButtonHeight(),
				LARGE_ICON_SIZE
					+ LARGE_ICON_TEXT_GAP
					+ textSize.height
					+ theme.buttonVerticalInset());
			return new RibbonButtonMetrics(displayText, new Dimension(preferredWidth, preferredHeight));
		}

		static RibbonButtonMetrics inline(AbstractButton button, int minWidth, int minHeight, int iconSize, RibbonTheme theme) {
			String text = button.getText() == null ? "" : button.getText();
			JLabel probe = new JLabel(text);
			probe.setFont(theme.buttonFont());
			FontMetrics metrics = probe.getFontMetrics(probe.getFont());
			int preferredWidth = Math.max(
				minWidth,
				iconSize + INLINE_ICON_TEXT_GAP + metrics.stringWidth(text) + INLINE_HORIZONTAL_PADDING)
				+ splitButtonExtraWidth(button);
			int preferredHeight = inlineHeight(metrics, minHeight, iconSize, theme);
			return new RibbonButtonMetrics(text, new Dimension(preferredWidth, preferredHeight));
		}

		static int inlineHeight(FontMetrics metrics, int minHeight, int iconSize, RibbonTheme theme) {
			return Math.max(minHeight, Math.max(iconSize, metrics.getHeight()) + theme.buttonVerticalInset());
		}

		String displayText() {
			return displayText;
		}

		Dimension preferredSize() {
			return preferredSize;
		}

		private static int splitButtonExtraWidth(AbstractButton button) {
			return Boolean.TRUE.equals(button.getClientProperty("MicroProject.ribbonSplit"))
				? SPLIT_BUTTON_EXTRA_WIDTH
				: 0;
		}
	}
}
