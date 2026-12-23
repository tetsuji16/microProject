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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.ResourceBundle;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

import com.formdev.flatlaf.FlatLaf;
import com.microproject.i18n.Messages;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.i18n.UsabilityText;
import com.microproject.ui.theme.MicroProjectThemeTokens;
import com.microproject.util.Environment;

class FlatLafSupportTest {
	@Test
	void japaneseOptionPaneButtonsMatchConfirmationDialogs() throws Exception {
		assertStandardButtonsMatchConfirmationDialogs(Locale.JAPAN);
	}

	@Test
	void englishOptionPaneButtonsMatchConfirmationDialogsWithoutShortcutSuffix() throws Exception {
		assertStandardButtonsMatchConfirmationDialogs(Locale.US);
		withLocale(Locale.US, () -> assertEquals(List.of("Yes", "No", "Cancel"),
				texts(PopupDialogSupport.createConfirmationOptions(JOptionPane.YES_NO_CANCEL_OPTION))));
	}

	@Test
	void standardButtonTextsSurviveThemeSwitchAndFollowTheLanguage() throws Exception {
		withLocale(Locale.JAPAN, () -> {
			for (boolean dark : new boolean[] { true, false }) {
				FlatLafSupport.reapplyLookAndFeel(dark);
				assertEquals("はい(Y)", UIManager.getString("OptionPane.yesButtonText"));
				assertEquals("キャンセル(C)", UIManager.getString("OptionPane.cancelButtonText"));
				assertEquals("キャンセル", UIManager.getString("ColorChooser.cancelText"));
			}
			Locale.setDefault(Locale.US);
			Messages.reset(); // as when the application rebuilds the desktop in another language
			assertEquals("Yes", UIManager.getString("OptionPane.yesButtonText"));
			assertEquals("Cancel", UIManager.getString("ColorChooser.cancelText"));
		});
	}

	@Test
	void languagesWithoutApplicationWordingKeepTheJdkButtonTexts() throws Exception {
		withLocale(Locale.GERMANY, () -> {
			FlatLafSupport.reapplyLookAndFeel(false);
			assertEquals("Ja", UIManager.getString("OptionPane.yesButtonText", Locale.GERMANY));
			assertEquals("Abbrechen", UIManager.getString("OptionPane.cancelButtonText", Locale.GERMANY));
		});
	}

	@Test
	void japaneseCancelButtonsUseOneWord() throws Exception {
		List<String> texts = new ArrayList<>();
		withLocale(Locale.JAPAN, () -> {
			FlatLafSupport.reapplyLookAndFeel(false);
			ResourceBundle client = ResourceBundle.getBundle("com.microproject.i18n.client");
			texts.add(client.getString("ButtonText.Cancel"));
			texts.add(client.getString("Text.Cancel"));
			texts.add(UsabilityText.text("dialog.cancel", "missing"));
			texts.add(UsabilityText.text("recovery.discard.cancel", "missing"));
			texts.add(UIManager.getString("OptionPane.cancelButtonText"));
			texts.add(UIManager.getString("ColorChooser.cancelText"));
		});
		Properties copy = new Properties();
		try (Reader reader = new InputStreamReader(FlatLafSupportTest.class.getResourceAsStream(
				"/com/microproject/i18n/nativeCodePage/client_ja.properties"), StandardCharsets.UTF_8)) {
			copy.load(reader);
		}
		texts.add(copy.getProperty("ButtonText.Cancel"));
		texts.add(copy.getProperty("Text.Cancel"));
		for (String text : texts)
			assertTrue(text.equals("キャンセル") || text.equals("キャンセル(C)"), texts.toString());
	}

	private static void assertStandardButtonsMatchConfirmationDialogs(Locale locale) throws Exception {
		withLocale(locale, () -> {
			FlatLafSupport.reapplyLookAndFeel(false);
			List<JButton> confirmation = buttons(
					PopupDialogSupport.createConfirmationOptions(JOptionPane.YES_NO_CANCEL_OPTION));
			List<JButton> standard = optionPaneButtons(JOptionPane.YES_NO_CANCEL_OPTION);
			assertEquals(texts(confirmation.toArray()), texts(standard.toArray()));
			assertEquals(confirmation.stream().map(JButton::getMnemonic).toList(),
					standard.stream().map(JButton::getMnemonic).toList());
			assertEquals(texts(PopupDialogSupport.createConfirmationOptions(JOptionPane.YES_NO_OPTION)),
					texts(optionPaneButtons(JOptionPane.YES_NO_OPTION).toArray()));
			assertEquals(List.of(UsabilityText.text("dialog.ok", "missing"), confirmation.get(2).getText()),
					texts(optionPaneButtons(JOptionPane.OK_CANCEL_OPTION).toArray()));
		});
	}

	private static List<JButton> buttons(Object[] options) {
		return Arrays.stream(options).map(JButton.class::cast).toList();
	}

	private static List<String> texts(Object[] options) {
		return buttons(options).stream().map(JButton::getText).toList();
	}

	private static List<JButton> optionPaneButtons(int optionType) {
		List<JButton> result = new ArrayList<>();
		collectButtons(new JOptionPane("message", JOptionPane.QUESTION_MESSAGE, optionType), result);
		return result;
	}

	private static void collectButtons(java.awt.Container container, List<JButton> result) {
		for (java.awt.Component child : container.getComponents()) {
			if (child instanceof JButton button)
				result.add(button);
			else if (child instanceof java.awt.Container nested)
				collectButtons(nested, result);
		}
	}

	private static void withLocale(Locale locale, Runnable body) throws Exception {
		Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(locale);
			Messages.reset();
			SwingUtilities.invokeAndWait(body);
		} finally {
			Locale.setDefault(previous);
			Messages.reset();
		}
	}

	@Test
	void initializeUsesNeutralOfficeTitleBarAndProjectGreenRibbonAccent() {
		FlatLafSupport.initialize();

		assertEquals(FlatLafSupport.isNativeWindowDecorationsEnabled(),
			javax.swing.JFrame.isDefaultLookAndFeelDecorated(),
			"unsupported platforms must retain OS decorations instead of a Java-painted title pane");
		assertEquals(FlatLafSupport.isNativeWindowDecorationsEnabled(),
			javax.swing.JDialog.isDefaultLookAndFeelDecorated());

		boolean dark = new GlobalPreferences().isDarkTheme();
		java.awt.Color titleBar = MicroProjectThemeTokens.dark().ribbonChromeBackground();
		if (!dark) titleBar = MicroProjectThemeTokens.light().ribbonChromeBackground();
		assertEquals(titleBar, UIManager.getColor("TitlePane.background"));
		assertEquals(titleBar, UIManager.getColor("TitlePane.inactiveBackground"));
		assertEquals(new java.awt.Color(dark ? 0x75DED0 : 0x005A57), UIManager.getColor("MicroProject.ribbonAccentColor"));
		assertEquals(FlatUiTheme.ribbonChromeBackground(), UIManager.getColor("MenuBar.background"));
		assertEquals(FlatUiTheme.ribbonChromeBackground(), UIManager.getColor("Menu.background"));
		if (Environment.isWindows() && FlatLaf.supportsNativeWindowDecorations()) {
			assertTrue(FlatLaf.isUseNativeWindowDecorations(),
				"Windows frames must use FlatLaf native decorations when the runtime supports them");
		}
	}

	@Test
	void titlePaneWindowButtonsUseOfficeHoverStates() {
		FlatLafSupport.initialize();

		boolean dark = new GlobalPreferences().isDarkTheme();
		assertEquals(new java.awt.Color(dark ? 0x3A3D42 : 0xE5E5E5), UIManager.getColor("TitlePane.buttonHoverBackground"));
		assertEquals(new java.awt.Color(dark ? 0x464A50 : 0xD6D6D6), UIManager.getColor("TitlePane.buttonPressedBackground"));
		assertEquals(UIManager.getColor("TitlePane.foreground"), UIManager.getColor("TitlePane.buttonHoverForeground"));
		assertEquals(UIManager.getColor("TitlePane.foreground"), UIManager.getColor("TitlePane.buttonPressedForeground"));
	}

	@Test
	void ensureInitializedRestoresFlatLafAfterAnotherLookAndFeelWasInstalled() throws Exception {
		UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());

		FlatLafSupport.ensureInitialized();

		String expected = new GlobalPreferences().isDarkTheme()
			? "com.formdev.flatlaf.FlatDarkLaf" : "com.formdev.flatlaf.FlatLightLaf";
		assertEquals(expected, UIManager.getLookAndFeel().getClass().getName());
	}

	@Test
	void initializeUsesSavedDarkAppearanceAndSemanticPalette() {
		GlobalPreferences preferences = new GlobalPreferences();
		boolean original = preferences.isDarkTheme();
		try {
			preferences.setDarkTheme(true);
			FlatLafSupport.initialize();
			assertEquals("com.formdev.flatlaf.FlatDarkLaf", UIManager.getLookAndFeel().getClass().getName());
			assertEquals(MicroProjectThemeTokens.dark().workspaceBackground(), UIManager.getColor("MicroProject.workspaceBackground"));
			assertEquals(MicroProjectThemeTokens.dark().tableForeground(), FlatUiSupport.tableForeground());
		} finally {
			preferences.setDarkTheme(original);
			FlatLafSupport.initialize();
		}
	}

	@Test
	void dialogComponentStylingCoversLegacySwingTree() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			FlatLafSupport.initialize();
			JPanel content = new JPanel(new BorderLayout());
			JButton button = new JButton("Close");
			JTable table = new JTable(2, 2);
			content.add(button, BorderLayout.SOUTH);
			content.add(new JScrollPane(table), BorderLayout.CENTER);

			FlatUiSupport.styleDialogComponents(content);

			assertEquals(FlatUiSupport.dialogSurfaceBackground(), button.getBackground());
			assertEquals(FlatUiSupport.spreadsheetBodyBackground(), table.getBackground());
			assertEquals(FlatUiSupport.spreadsheetGridColor(), table.getGridColor());
			assertEquals(FlatUiSupport.dialogButtonHeight(), button.getMinimumSize().height);
			assertEquals(FlatUiSupport.viewportBackground(), table.getParent().getBackground());
		});
	}

	@Test
	void dialogComponentStylingUsesThemeFontAndSurfacesForStandardControls() {
		FlatLafSupport.initialize();
		JPanel content = new JPanel();
		JComboBox<String> comboBox = new JComboBox<>(new String[] { "A" });
		JSpinner spinner = new JSpinner();
		JList<String> list = new JList<>(new String[] { "A" });
		JTextField textField = new JTextField();
		content.add(comboBox);
		content.add(spinner);
		content.add(list);
		content.add(textField);

		FlatUiSupport.styleDialogComponents(content);

		assertEquals(FlatUiSupport.uiFont(), comboBox.getFont());
		assertEquals(FlatUiSupport.uiFont(), spinner.getFont());
		assertEquals(FlatUiSupport.uiFont(), list.getFont());
		assertEquals(FlatUiSupport.uiFont(), textField.getFont());
		assertEquals(FlatUiSupport.dataSurfaceBackground(), list.getBackground());
	}

	@Test
	void userFontPreferenceUpdatesSwingDefaultsAndResetUsesPlatformBaseline() {
		FlatLafSupport.initialize();
		java.awt.Font platformFont = UIManager.getFont("defaultFont");
		try {
			FlatLafSupport.applyUserFontPreference("Dialog", 14);
			for (String key : new String[] { "defaultFont", "Label.font", "Button.font", "TextField.font",
					"ComboBox.font", "List.font", "Table.font", "TabbedPane.font" }) {
				java.awt.Font font = UIManager.getFont(key);
				assertEquals("Dialog", font.getFamily(), key + " family");
				assertEquals(14.0f, font.getSize2D(), key + " size");
			}
			assertEquals(java.awt.Font.BOLD, UIManager.getFont("TableHeader.font").getStyle());

			FlatLafSupport.applyUserFontPreference("", 0);
			assertEquals(platformFont, UIManager.getFont("defaultFont"), "reset must restore the platform font baseline");
			assertEquals(platformFont, UIManager.getFont("Label.font"));
		} finally {
			FlatLafSupport.initialize();
		}
	}

	@Test
	void userFontWithoutJapaneseGlyphsFallsBackToPlatformFont() {
		FlatLafSupport.initialize();
		java.awt.Font platformFont = UIManager.getFont("defaultFont");
		String unsupportedFamily = Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())
				.filter(name -> new Font(name, Font.PLAIN, 12).canDisplayUpTo("日本語") >= 0)
				.findFirst()
				.orElse(null);
		Assumptions.assumeTrue(unsupportedFamily != null,
				"This system has no installed font family that lacks Japanese glyphs");
		try {
			FlatLafSupport.applyUserFontPreference(unsupportedFamily, 14);
			Font applied = UIManager.getFont("defaultFont");
			assertEquals(platformFont.getFamily(), applied.getFamily(), "unsupported CJK font should use platform baseline");
			assertEquals(14.0f, applied.getSize2D(), "requested size should be retained on fallback");
			assertTrue(applied.canDisplayUpTo("日本語") < 0, "applied font should display Japanese");
		} finally {
			FlatLafSupport.applyUserFontPreference("", 0);
		}
	}

}
