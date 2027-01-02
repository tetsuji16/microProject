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
package com.microproject.ui.util;

import java.awt.Font;
import java.awt.event.KeyEvent;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.function.Supplier;
import java.util.stream.Stream;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.microproject.i18n.Messages;
import com.microproject.preference.ConfigurationFile;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.i18n.UsabilityText;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.util.Environment;
import com.microproject.util.UiServices;

/**
 * Centralized FlatLaf bootstrap for the desktop application.
 */
public final class FlatLafSupport {
	private static final Logger logger = Logger.getLogger(FlatLafSupport.class.getName());
	private static boolean initialized;
	private static volatile boolean nativeWindowDecorationsEnabled;
	private static Font platformDefaultFont;
	private static Font appliedUiFont;
	private static final int MS_PROJECT_UI_FONT_SIZE = 12;
	private static final String MS_PROJECT_FONT = "Segoe UI";
	private static final String JAPANESE_FONT_SAMPLE = "日本語";
	private static final String JAPANESE_UI_FONT = "Yu Gothic UI";
	private static final String LEGACY_JAPANESE_UI_FONT = "Meiryo UI";

	private FlatLafSupport() {
	}

	public static synchronized void initialize() {
		try {
			Environment.setNewLook(true);
			nativeWindowDecorationsEnabled = configureNativeWindowDecorations();

			// Use FlatLaf decorations only when Windows native support is available.
			// Otherwise retain OS-owned frames instead of creating a Java-painted
			// title bar that cannot provide the required Windows shell behavior.
			boolean useLookAndFeelDecorations = nativeWindowDecorationsEnabled;
			JFrame.setDefaultLookAndFeelDecorated(useLookAndFeelDecorations);
			JDialog.setDefaultLookAndFeelDecorated(useLookAndFeelDecorations);

			UiServices.setFileChooserProvider(new SwingFileChooserProvider());
			setupLookAndFeel(new GlobalPreferences().isDarkTheme(), createDefaultFont());
		} catch (Exception ex) {
			logger.log(Level.WARNING, "Failed to initialize LaF", ex);
		} finally {
			initialized = true;
		}
	}

	/** Installs the FlatLaf look and feel, font defaults and microProject tokens for one theme. */
	private static void setupLookAndFeel(boolean darkTheme, Font defaultFont) {
		FlatLaf.setGlobalExtraDefaults(MicroProjectTheme.lookAndFeelAccents(darkTheme));
		if (darkTheme)
			FlatDarkLaf.setup();
		else
			FlatLightLaf.setup();
		Environment.setNewLaf(isFlatLafLookAndFeel());
		if (isFlatLafLookAndFeel() && com.formdev.flatlaf.util.SystemInfo.isWindows)
			NativeFileDialogs.installWindowsSwingFallbackUi();

		if (defaultFont != null) {
			platformDefaultFont = platformDefaultFont == null ? defaultFont : platformDefaultFont;
			appliedUiFont = defaultFont;
			applyUIFontDefaults(defaultFont);
			applyEnvironmentFonts(defaultFont);
		}
		if (darkTheme)
			MicroProjectTheme.installDark();
		else
			MicroProjectTheme.installLight();
		// Swing takes these delays from the manager only; a description needs more than its 4 seconds.
		javax.swing.ToolTipManager toolTips = javax.swing.ToolTipManager.sharedInstance();
		toolTips.setInitialDelay(500);
		toolTips.setReshowDelay(100);
		toolTips.setDismissDelay(12_000);
		UIManager.put("Component.hideMnemonics", Boolean.FALSE);
		installStandardButtonTexts();
	}

	/**
	 * Re-runs the look-and-feel setup for the requested theme (keeping the
	 * current UI font) without touching window decoration policy. Callers must
	 * refresh component trees afterwards; see
	 * {@link com.microproject.ui.theme.ThemeManager#applyTheme(boolean)}.
	 */
	/**
	 * Gives the buttons of {@code JOptionPane} and {@code JColorChooser} the wording of the application's own
	 * dialogs. These are active values, so they follow a later change of the application language. In a language
	 * without application wording they yield nothing, and the JDK translation stays.
	 */
	private static void installStandardButtonTexts() {
		putConfirmationText("OptionPane.okButtonText", "dialog.ok");
		putConfirmationText("OptionPane.yesButtonText", "dialog.yes");
		putConfirmationText("OptionPane.noButtonText", "dialog.no");
		putConfirmationText("OptionPane.cancelButtonText", "dialog.cancel");
		// BasicOptionPaneUI reads mnemonics as decimal strings
		putText("OptionPane.yesButtonMnemonic", () -> String.valueOf(KeyEvent.VK_Y));
		putText("OptionPane.noButtonMnemonic", () -> String.valueOf(KeyEvent.VK_N));
		putText("OptionPane.cancelButtonMnemonic", () -> String.valueOf(KeyEvent.VK_C));
		putText("ColorChooser.okText", () -> UsabilityText.text("dialog.ok", "OK"));
		// the color chooser's cancel button has no key, so it does not show one
		putText("ColorChooser.cancelText", () -> Messages.getString("ButtonText.Cancel"));
	}

	private static void putConfirmationText(String key, String message) {
		UIManager.put(key, (UIDefaults.ActiveValue) table -> UsabilityText.applicationWording(message, Locale.getDefault()));
	}

	private static void putText(String key, Supplier<String> text) {
		UIManager.put(key, (UIDefaults.ActiveValue) table -> hasLegacyButtonOverrides() ? text.get() : null);
	}

	/** Retain the previous keyboard mnemonics and color chooser policy unchanged. */
	private static boolean hasLegacyButtonOverrides() {
		String language = Locale.getDefault().getLanguage();
		return language.equals(Locale.ENGLISH.getLanguage()) || language.equals(Locale.JAPANESE.getLanguage());
	}

	public static synchronized void reapplyLookAndFeel(boolean darkTheme) {
		Font font = appliedUiFont != null ? appliedUiFont : createDefaultFont();
		setupLookAndFeel(darkTheme, font);
		initialized = true;
	}

	public static synchronized void ensureInitialized() {
		if (!LocaleOrientation.current().isLeftToRight()) LocaleOrientation.followOptionPanes();
		if (!initialized || !isFlatLafLookAndFeel()) {
			initialize();
		}
	}

	/** Applies a persisted user font choice from the platform font baseline. */
	public static synchronized void applyUserFontPreference(String family, int size) {
		if (platformDefaultFont == null) {
			platformDefaultFont = createDefaultFont();
		}
		Font preferred = platformDefaultFont;
		if (family != null && !family.isBlank()) {
			Font requested = new Font(family, Font.PLAIN, preferred.getSize());
			// The platform baseline is selected specifically for Japanese glyph
			// coverage. A persisted user font must meet the same requirement or
			// Swing controls (including dialogs) can render Japanese as tofu.
			if (requested.canDisplayUpTo(JAPANESE_FONT_SAMPLE) < 0) {
				preferred = requested;
			}
		}
		if (size > 0) {
			preferred = preferred.deriveFont((float) size);
		}
		appliedUiFont = preferred;
		applyUIFontDefaults(preferred);
		applyEnvironmentFonts(preferred);
	}

	/**
	 * Enables FlatLaf's native window shell before any application frame is
	 * created. FlatLaf remains the sole owner of the caption, system menu,
	 * resize border, and window buttons; unsupported platforms keep their
	 * normal Swing/OS decoration fallback.
	 */
	private static boolean configureNativeWindowDecorations() {
		if (!Environment.isWindows()
			|| "false".equalsIgnoreCase(System.getProperty("flatlaf.useWindowDecorations"))
			|| !FlatLaf.supportsNativeWindowDecorations()) {
			return false;
		}
		FlatLaf.setUseNativeWindowDecorations(true);
		return true;
	}

	/** Returns whether FlatLaf's Windows native window shell was enabled at startup. */
	public static boolean isNativeWindowDecorationsEnabled() {
		return nativeWindowDecorationsEnabled;
	}

	private static Font createDefaultFont() {
		return createDefaultFont(Locale.getDefault(), ConfigurationFile.getProcessDisplayLocale());
	}

	/** @param windows the display language of the system, read before the app chose its own */
	static Font createDefaultFont(Locale ui, Locale windows) {
		String fontName;
		if (Environment.isWindows()) {
			// As Microsoft Office: Segoe UI. Where Japanese is expected, Yu Gothic UI, whose Latin letters follow
			// Segoe UI, so that Japanese task names do not fall to the JDK's MS Gothic.
			boolean japanese = Stream.of(ui, windows).anyMatch(l -> l.getLanguage().equals(Locale.JAPANESE.getLanguage()));
			fontName = japanese
				? firstDisplayable(JAPANESE_FONT_SAMPLE, JAPANESE_UI_FONT, "Yu Gothic", LEGACY_JAPANESE_UI_FONT, "Meiryo", MS_PROJECT_FONT, "SansSerif")
				: firstAvailable(MS_PROJECT_FONT, JAPANESE_UI_FONT, "SansSerif");
		} else if (isMac()) {
			fontName = firstDisplayable(JAPANESE_FONT_SAMPLE, "Hiragino Sans", "Hiragino Kaku Gothic ProN", "Hiragino Kaku Gothic Pro", "SansSerif");
		} else if (isLinux()) {
			fontName = firstDisplayable(JAPANESE_FONT_SAMPLE, "Noto Sans JP", "Noto Sans CJK JP", "Droid Sans Fallback", "SansSerif");
		} else {
			fontName = firstAvailable("SansSerif");
		}
		return fontName == null ? null : FontUtil.withFallback(new Font(fontName, Font.PLAIN, MS_PROJECT_UI_FONT_SIZE));
	}

	private static void applyUIFontDefaults(Font baseFont) {
		FontUIResource plain = new FontUIResource(baseFont);
		FontUIResource bold = new FontUIResource(baseFont.deriveFont(Font.BOLD));
		UIManager.put("defaultFont", plain);
		UIManager.put("Label.font", plain);
		UIManager.put("Button.font", plain);
		UIManager.put("CheckBox.font", plain);
		UIManager.put("RadioButton.font", plain);
		UIManager.put("ToggleButton.font", plain);
		UIManager.put("Menu.font", plain);
		UIManager.put("MenuItem.font", plain);
		UIManager.put("PopupMenu.font", plain);
		UIManager.put("ToolTip.font", plain);
		UIManager.put("ComboBox.font", plain);
		UIManager.put("List.font", plain);
		UIManager.put("Tree.font", plain);
		UIManager.put("Table.font", plain);
		UIManager.put("TableHeader.font", bold);
		UIManager.put("TextField.font", plain);
		UIManager.put("PasswordField.font", plain);
		UIManager.put("TextArea.font", plain);
		UIManager.put("TextPane.font", plain);
		UIManager.put("EditorPane.font", plain);
		UIManager.put("FormattedTextField.font", plain);
		UIManager.put("Spinner.font", plain);
		UIManager.put("Slider.font", plain);
		UIManager.put("TabbedPane.font", plain);
		UIManager.put("ToolBar.font", plain);
		UIManager.put("OptionPane.font", plain);
		UIManager.put("TitledBorder.font", bold);
	}

	private static void applyEnvironmentFonts(Font baseFont) {
		String family = baseFont.getFamily();
		Environment.setFont(family, Environment.DEFAULT_FONT);
		Environment.setFont(family + " PLAIN 11", Environment.NETWORK_FONT);
		Environment.setFont(family + " BOLD 11", Environment.GANTT_ANNOTATIONS_FONT);
	}

	private static String firstAvailable(String... candidates) {
		String[] available = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
		for (String candidate : candidates) {
			for (String family : available) {
				if (family.equals(candidate)) {
					return candidate;
				}
			}
		}
		return candidates.length > 0 ? candidates[candidates.length - 1] : null;
	}

	private static String firstDisplayable(String sample, String... candidates) {
		String fallback = firstAvailable(candidates);
		for (String candidate : candidates) {
			String family = firstAvailable(candidate);
			if (family == null)
				continue;
			Font font = new Font(family, Font.PLAIN, MS_PROJECT_UI_FONT_SIZE);
			if (font.canDisplayUpTo(sample) < 0)
				return family;
		}
		return fallback;
	}

	private static boolean isMac() {
		String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		return osName.startsWith("mac");
	}

	private static boolean isLinux() {
		String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		return osName.startsWith("linux");
	}

	public static boolean isFlatLafLookAndFeel() {
		if (UIManager.getLookAndFeel() == null) {
			return false;
		}
		String className = UIManager.getLookAndFeel().getClass().getName();
		return className != null && className.startsWith("com.formdev.flatlaf.");
	}
}
