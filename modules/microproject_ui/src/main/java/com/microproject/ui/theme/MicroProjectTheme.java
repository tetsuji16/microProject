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
package com.microproject.ui.theme;

import java.awt.Color;

import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ColorUIResource;

import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;

/**
 * Installs microProject semantic defaults on top of FlatLaf.
 */
public final class MicroProjectTheme {
	private static final MicroProjectThemeTokens LIGHT_TOKENS = MicroProjectThemeTokens.light();
	private static final MicroProjectThemeTokens DARK_TOKENS = MicroProjectThemeTokens.dark();
	private static volatile MicroProjectThemeTokens currentTokens = LIGHT_TOKENS;
	private static final ScopedValue<Boolean> ON_PAPER = ScopedValue.newInstance();

	private MicroProjectTheme() {
	}

	public static void installLight() {
		install(false);
	}

	public static void installDark() {
		install(true);
	}

	/**
	 * The accent variables FlatLaf derives its default buttons, selections, check marks and focus
	 * colors from. Dark mode needs two shades: a light one for lines and marks on the dark surface,
	 * and a deep one for areas that carry light text.
	 */
	public static Map<String, String> lookAndFeelAccents(boolean dark) {
		String accent = hex((dark ? DARK_TOKENS : LIGHT_TOKENS).accentColor());
		if (!dark)
			return Map.of("@accentColor", accent, "@cellFocusColor", accent);
		String fill = hex(new Color(0x2C615D));
		return Map.of("@accentBaseColor", accent, "@accentBase2Color", accent, "@accentFocusColor", accent,
			"@accentLinkColor", accent, "@accentSliderColor", accent, "@accentUnderlineColor", accent,
			"@accentSelectionBackground", fill, "@accentButtonDefaultBackground", fill,
			"@selectionInactiveBackground", hex(DARK_TOKENS.tableSelectionBackground()));
	}

	private static String hex(Color color) {
		return String.format("#%06x", color.getRGB() & 0xffffff);
	}

	private static void install(boolean dark) {
		MicroProjectThemeTokens tokens = dark ? DARK_TOKENS : LIGHT_TOKENS;
		currentTokens = tokens;
		Border dialogBorder = BorderFactory.createCompoundBorder(
			BorderFactory.createLineBorder(ThemeColor.of(() -> tokens().borderColor())),
			BorderFactory.createEmptyBorder(tokens.contentSpacing(), tokens.sectionSpacing(), tokens.contentSpacing(), tokens.sectionSpacing()));
		put("MicroProject.ribbonChromeBackground", tokens.ribbonChromeBackground());
		put("MicroProject.ribbonSurfaceBackground", tokens.ribbonSurfaceBackground());
		// These accents match the application mark without tinting status or risk indicators.
		put("MicroProject.ribbonAccentColor", tokens.accentColor());
		put("MicroProject.workspaceBackground", tokens.workspaceBackground());
		put("MicroProject.dialogBackground", tokens.dialogBackground());
		put("MicroProject.dialogSurfaceBackground", tokens.dialogSurfaceBackground());
		put("MicroProject.borderColor", tokens.borderColor());
		put("MicroProject.separatorColor", tokens.separatorColor());
		put("MicroProject.accentColor", tokens.accentColor());
		put("MicroProject.spreadsheetBodyBackground", tokens.spreadsheetBodyBackground());
		put("MicroProject.assignmentCompleteBackground", color(dark, 0xE5F0E5, 0x293D30));
		put("MicroProject.assignmentPartialBackground", color(dark, 0xFFF3D9, 0x483E27));
		put("MicroProject.spreadsheetHighlightBackground", color(dark, 0xFFEB84, 0x4D4100));
		put("MicroProject.spreadsheetReadOnlyForeground", tokens.spreadsheetReadOnlyForeground());
		put("MicroProject.spreadsheetHeaderBackground", tokens.spreadsheetHeaderBackground());
		put("MicroProject.spreadsheetHeaderSelectedBackground", tokens.spreadsheetHeaderSelectedBackground());
		put("MicroProject.spreadsheetRangeSelectionBackground", tokens.spreadsheetRangeSelectionBackground());
		put("MicroProject.spreadsheetActiveCellBorder", tokens.spreadsheetActiveCellBorder());
		put("MicroProject.spreadsheetGridColor", tokens.spreadsheetGridColor());
		put("MicroProject.dialogButtonHeight", Integer.valueOf(tokens.dialogButtonHeight()));
		put("MicroProject.dialogCornerRadius", Integer.valueOf(tokens.dialogCornerRadius()));
		put("MicroProject.contentSpacing", Integer.valueOf(tokens.contentSpacing()));
		put("MicroProject.sectionSpacing", Integer.valueOf(tokens.sectionSpacing()));
		put("MicroProject.ribbonChromeHeight", Integer.valueOf(tokens.ribbonChromeHeight()));
		put("MicroProject.ribbonChromeVerticalInset", Integer.valueOf(tokens.ribbonChromeVerticalInset()));
		put("MicroProject.ribbonHorizontalInset", Integer.valueOf(tokens.ribbonHorizontalInset()));
		put("MicroProject.ribbonTabHeight", Integer.valueOf(tokens.ribbonTabHeight()));
		put("MicroProject.ribbonTabHorizontalPadding", Integer.valueOf(tokens.ribbonTabHorizontalPadding()));
		put("MicroProject.ribbonTabVerticalPadding", Integer.valueOf(tokens.ribbonTabVerticalPadding()));
		put("MicroProject.ribbonSurfaceHeight", Integer.valueOf(tokens.ribbonSurfaceHeight()));
		put("MicroProject.ribbonBandVerticalInset", Integer.valueOf(tokens.ribbonBandVerticalInset()));
		put("MicroProject.ribbonButtonVerticalInset", Integer.valueOf(tokens.ribbonButtonVerticalInset()));
		put("MicroProject.ribbonSearchHeight", Integer.valueOf(tokens.ribbonSearchHeight()));
		put("MicroProject.ribbonSearchPreferredWidth", Integer.valueOf(tokens.ribbonSearchPreferredWidth()));
		put("MicroProject.ribbonSearchMaxWidth", Integer.valueOf(tokens.ribbonSearchMaxWidth()));
		put("MicroProject.ribbonCornerRadius", Integer.valueOf(tokens.ribbonCornerRadius()));
		put("MicroProject.ribbonButtonArc", Integer.valueOf(tokens.ribbonButtonArc()));
		put("MicroProject.ribbonQuickAccessButtonSize", Integer.valueOf(tokens.ribbonQuickAccessButtonSize()));
		put("MicroProject.ribbonLargeButtonHeight", Integer.valueOf(tokens.ribbonLargeButtonHeight()));
		put("MicroProject.ribbonLargeButtonMinWidth", Integer.valueOf(tokens.ribbonLargeButtonMinWidth()));
		put("MicroProject.ribbonInlineButtonHeight", Integer.valueOf(tokens.ribbonInlineButtonHeight()));
		put("MicroProject.ribbonInlineButtonMediumMinWidth", Integer.valueOf(tokens.ribbonInlineButtonMediumMinWidth()));
		put("MicroProject.ribbonInlineButtonSmallMinWidth", Integer.valueOf(tokens.ribbonInlineButtonSmallMinWidth()));
		put("MicroProject.ribbonBandTitleHeight", Integer.valueOf(tokens.ribbonBandTitleHeight()));
		// The current Office title row is a quiet neutral surface; the app's
		// identity belongs in its accent states (selected tab and focus), not a
		// saturated full-width title bar.
		put("MicroProject.officeTitleBarBackground", tokens.ribbonChromeBackground());
		put("MicroProject.officeTitleBarForeground", tokens.tableForeground());
		put("TitlePane.background", tokens.ribbonChromeBackground());
		put("TitlePane.inactiveBackground", tokens.ribbonChromeBackground());
		put("TitlePane.foreground", tokens.tableForeground());
		put("TitlePane.inactiveForeground", tokens.tableForeground());
		// Keep the custom Office chrome's iconify/maximize buttons visibly
		// interactive.  FlatLaf gives the close button a dedicated red hover
		// state, while the other title-pane buttons otherwise inherit a
		// look-and-feel default that is not guaranteed to be present after the
		// title-bar background is replaced by the MSP-style ribbon chrome.
		put("TitlePane.buttonHoverBackground", color(dark, 0xE5E5E5, 0x3A3D42));
		put("TitlePane.buttonPressedBackground", color(dark, 0xD6D6D6, 0x464A50));
		put("TitlePane.buttonHoverForeground", tokens.tableForeground());
		put("TitlePane.buttonPressedForeground", tokens.tableForeground());
		put("TitlePane.unifiedBackground", Boolean.TRUE);
		put("MenuBar.background", tokens.ribbonChromeBackground());
		put("MenuBar.borderColor", tokens.ribbonChromeBackground());
		put("Menu.background", tokens.ribbonChromeBackground());
		put("MenuItem.background", tokens.ribbonChromeBackground());
		put("Panel.background", tokens.panelBackground());
		put("OptionPane.background", tokens.dialogBackground());
		put("OptionPane.messageArea.background", tokens.dialogBackground());
		put("OptionPane.buttonArea.background", tokens.dialogBackground());
		put("OptionPane.border", new BorderUIResource(dialogBorder));
		// Text is measured at 100% and drawn at the display scale; these leave room for the difference.
		for (Class<?> ui : new Class<?>[] { ScaledLabelUI.class, ScaledTextFieldUI.class,
				ScaledFormattedTextFieldUI.class }) {
			String id = ui == ScaledLabelUI.class ? "LabelUI"
					: ui == ScaledTextFieldUI.class ? "TextFieldUI" : "FormattedTextFieldUI";
			put(id, ui.getName());
			put(ui.getName(), ui);
		}
		put("Table.background", tokens.spreadsheetBodyBackground());
		put("Table.foreground", tokens.tableForeground());
		put("Table.selectionBackground", tokens.spreadsheetRangeSelectionBackground());
		put("Table.selectionForeground", tokens.tableSelectionForeground());
		put("Table.alternateRowColor", tokens.spreadsheetBodyBackground());
		put("Table.gridColor", tokens.spreadsheetGridColor());
		put("Table.columnSelection", new ColumnSelectionIcon());
		// Lists and trees sit beside tables in the same panes, so they share their colors.
		for (String component : new String[] { "List", "Tree" }) {
			put(component + ".background", tokens.spreadsheetBodyBackground());
			put(component + ".foreground", tokens.tableForeground());
			put(component + ".selectionBackground", tokens.tableSelectionBackground());
			put(component + ".selectionForeground", tokens.tableSelectionForeground());
			put(component + ".selectionInactiveBackground", tokens.tableSelectionBackground());
			put(component + ".selectionInactiveForeground", tokens.tableSelectionForeground());
		}
		put("Tree.textBackground", tokens.spreadsheetBodyBackground());
		put("Tree.textForeground", tokens.tableForeground());
		put("TableHeader.background", tokens.headerBackground());
		put("TableHeader.foreground", tokens.headerForeground());
		// The ribbon is as light as a tool tip, so the tip needs an edge of its own.
		Color toolTipBorder = color(dark, 0xD1D1D1, 0x42464D);
		put("ToolTip.background", color(dark, 0xFFFFFF, 0x2B2F36));
		put("ToolTip.foreground", color(dark, 0x201F1E, 0xF3F3F3));
		put("ToolTip.border", new BorderUIResource(BorderFactory.createCompoundBorder(
			BorderFactory.createLineBorder(toolTipBorder), BorderFactory.createEmptyBorder(4, 8, 4, 8))));
		put("Component.borderColor", tokens.borderColor());
		put("Separator.foreground", tokens.separatorColor());
		put("Component.focusColor", tokens.accentColor());
		put("ProgressBar.foreground", tokens.accentColor());
		put("Actions.Blue", tokens.accentColor());
		put("Actions.Red", tokens.errorColor());
		put("Component.errorFocusColor", tokens.errorColor());
		// The border copies its colors when it is made, so make it after the look and feel has its own.
		for (String key : new String[] { "ScrollPane.border", "Table.scrollPaneBorder" })
			put(key, (UIDefaults.LazyValue) defaults -> new ContentScrollPaneBorder());
		put("MicroProject.ribbonTopLineColor", color(dark, 0xD1D1D1, 0x3B3F45));
		put("MicroProject.ribbonSurfaceBorderColor", color(dark, 0xD1D1D1, 0x42464D));
		put("MicroProject.ribbonTabHoverColor", color(dark, 0xE6F4F2, 0x263D3D));
		put("MicroProject.ribbonTabBorderHoverColor", color(dark, 0xA1CFC9, 0x476865));
		put("MicroProject.ribbonTabUnderlineColor", tokens.accentColor());
		put("MicroProject.ribbonBandSeparatorColor", color(dark, 0xD8E0EA, 0x41464D));
		// Hints and secondary text are read, so they need more contrast than a disabled component has.
		Color secondary = color(dark, 0x616161, 0xC2C6CC);
		put("MicroProject.secondaryForeground", secondary);
		put("MicroProject.ribbonBandTitleForeground", secondary);
		put("TextField.placeholderForeground", secondary);
		put("MicroProject.ribbonIconColor", color(dark, 0x323130, 0xD5D8DD));
		put("MicroProject.ribbonIconDisabledColor", color(dark, 0xA19F9D, 0x858B93));
		put("MicroProject.ribbonCommandHoverBackground", color(dark, 0xE6F4F2, 0x263D3D));
		put("MicroProject.ribbonCommandPressedBackground", color(dark, 0xC5E5E1, 0x335453));
		put("MicroProject.ribbonCommandSelectedBackground", color(dark, 0xD4F4EF, 0x29534F));
		put("MicroProject.ribbonTabPressedBackground", color(dark, 0xDBEFEC, 0x335453));
		put("MicroProject.chromeButtonPressedBackground", color(dark, 0xE2E5E9, 0x3F444B));
		put("MicroProject.chromeButtonActiveBackground", color(dark, 0xE6F4F2, 0x263D3D));
		put("MicroProject.chromeButtonHoverBackground", color(dark, 0xECECEC, 0x35393F));
		put("MicroProject.switchTrackBackground", color(dark, 0xC6CBD1, 0x555B64));
		// Value controls use the brighter brand tint; command icons can stay neutral.
		Color valueAccent = dark ? tokens.accentColor() : new Color(0x128178);
		put("MicroProject.switchTrackSelectedBackground", valueAccent);
		installSliderAccent(dark, valueAccent, FlatUiSupport.isWindowsHighContrast());
	}

	/**
	 * Registers a default. Colors must be UI resources: a UI update replaces only those,
	 * and a plain color would stay on every component after a theme switch.
	 */
	private static void put(String key, Object value) {
		UIManager.put(key, value instanceof Color color ? new ColorUIResource(color) : value);
	}

	static void installSliderAccent(boolean dark, Color accent, boolean highContrast) {
		Color interaction = dark ? Color.WHITE : Color.BLACK;
		// Null removes our override and exposes the Look-and-Feel's existing defaults.
		put("Slider.trackValueColor", highContrast ? null : accent);
		put("Slider.thumbColor", highContrast ? null : accent);
		put("Slider.hoverThumbColor", highContrast ? null : ColorLuminance.mix(accent, interaction, 0.08f));
		put("Slider.pressedThumbColor", highContrast ? null : ColorLuminance.mix(accent, interaction, 0.13f));
	}

	public static MicroProjectThemeTokens tokens() {
		return isPaper() ? LIGHT_TOKENS : currentTokens;
	}

	/**
	 * Runs a drawing that goes to paper (print, preview or PDF): semantic colors
	 * resolve to the light palette on this thread, whatever the screen theme is.
	 */
	public static void onPaper(Runnable drawing) {
		ScopedValue.where(ON_PAPER, Boolean.TRUE).run(drawing);
	}

	public static boolean isPaper() {
		return ON_PAPER.isBound();
	}

	private static java.awt.Color color(boolean dark, int light, int darkValue) {
		return new java.awt.Color(dark ? darkValue : light);
	}
}
