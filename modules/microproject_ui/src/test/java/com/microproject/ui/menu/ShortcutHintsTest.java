/*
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
 */
package com.microproject.ui.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import java.util.Locale;
import java.util.Map;

import javax.swing.InputMap;
import javax.swing.JLabel;
import javax.swing.KeyStroke;
import javax.swing.UIManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ShortcutHintsTest {
	private static final int CTRL = InputEvent.CTRL_DOWN_MASK;
	private static final int SHIFT = InputEvent.SHIFT_DOWN_MASK;
	private static final int ALT = InputEvent.ALT_DOWN_MASK;

	private final Locale previous = Locale.getDefault();

	@BeforeEach
	void useEnglish() {
		Locale.setDefault(Locale.US);
	}

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previous);
	}

	private static String describe(int keyCode, int modifiers) {
		return ShortcutHints.describe(KeyStroke.getKeyStroke(keyCode, modifiers));
	}

	@Test
	void describesKeysInEnglish() {
		assertEquals("Ctrl+S", describe(KeyEvent.VK_S, CTRL));
		assertEquals("Ctrl+Shift+F5", describe(KeyEvent.VK_F5, CTRL | SHIFT));
		assertEquals("Cmd+N", describe(KeyEvent.VK_N, InputEvent.META_DOWN_MASK));
		assertEquals("Alt+Shift+Right Arrow", describe(KeyEvent.VK_RIGHT, ALT | SHIFT));
		assertEquals("Alt+Shift+=", describe(KeyEvent.VK_EQUALS, ALT | SHIFT));
		assertEquals("Alt+Shift+Hyphen", describe(KeyEvent.VK_MINUS, ALT | SHIFT));
		assertEquals("Ctrl+Period", describe(KeyEvent.VK_PERIOD, CTRL));
		assertEquals("Ctrl+Shift+Spacebar", describe(KeyEvent.VK_SPACE, CTRL | SHIFT));
		assertEquals("Ctrl+Num /", describe(KeyEvent.VK_DIVIDE, CTRL));
		assertEquals("Ctrl+/", describe(KeyEvent.VK_SLASH, CTRL));
		assertEquals("Delete", describe(KeyEvent.VK_DELETE, 0));
		assertEquals("F1", describe(KeyEvent.VK_F1, 0));
	}

	@Test
	void describesKeysInJapanese() {
		Locale.setDefault(Locale.JAPAN);
		assertEquals("Alt+Shift+→", describe(KeyEvent.VK_RIGHT, ALT | SHIFT));
		assertEquals("Alt+Shift+←", describe(KeyEvent.VK_LEFT, ALT | SHIFT));
		assertEquals("Alt+Shift+テンキー +", describe(KeyEvent.VK_ADD, ALT | SHIFT));
		assertEquals("Alt+Shift+ハイフン", describe(KeyEvent.VK_MINUS, ALT | SHIFT));
		assertEquals("Ctrl+テンキー *", describe(KeyEvent.VK_MULTIPLY, CTRL));
		assertEquals("Ctrl+Shift+Space", describe(KeyEvent.VK_SPACE, CTRL | SHIFT));
	}

	@Test
	void screenTipHasTheNameAndShortcutInBoldThenTheDescription() {
		KeyStroke ctrlS = KeyStroke.getKeyStroke(KeyEvent.VK_S, CTRL);
		assertEquals("<html><b>Save (Ctrl+S)</b><div style='margin-top:4px;'>Write the file</div></html>",
			ShortcutHints.screenTip("Save", ctrlS, "Write the file"));
		assertEquals("<html><b>Save (Ctrl+S)</b></html>", ShortcutHints.screenTip("Save", ctrlS, null));
		assertEquals("<html>Write the file</html>", ShortcutHints.screenTip(null, ctrlS, "Write the file"));
		assertEquals("<html><b>A &amp; B</b><div style='margin-top:4px;'>x &lt; y</div></html>",
			ShortcutHints.screenTip("A & B", null, "x < y"));
		assertNull(ShortcutHints.screenTip(null, ctrlS, null));
	}

	@Test
	void leavesOutARepeatedNameAndTheEndOfACaption() {
		KeyStroke ctrlX = KeyStroke.getKeyStroke(KeyEvent.VK_X, CTRL);
		assertEquals("<html><b>Cut (Ctrl+X)</b></html>", ShortcutHints.screenTip("Cut", ctrlX, "Cut..."));
		assertEquals("<html><b>Font (Ctrl+X)</b></html>", ShortcutHints.screenTip("Font...", ctrlX, "Font"));
		assertEquals("<html><b>Status Date</b></html>", ShortcutHints.screenTip("Status Date:", null, null));
	}

	@Test
	void onlyALongDescriptionGetsAWidth() {
		Object font = UIManager.get("ToolTip.font");
		UIManager.put("ToolTip.font", new Font(Font.DIALOG, Font.PLAIN, 12));
		try {
			assertFalse(ShortcutHints.screenTip("Fit", null, "Short text").contains("width"));
			String tip = ShortcutHints.screenTip("Fit", null, "A long description that goes on ".repeat(6));
			JLabel shown = new JLabel(tip);
			assertTrue(tip.contains("width"), tip);
			assertTrue(shown.getPreferredSize().width <= 280, "wrapped width: " + shown.getPreferredSize().width);
			// A text slightly too long for one line gives two lines of about the same length.
			JLabel two = new JLabel(ShortcutHints.screenTip("Fit", null, "word ".repeat(1 + 280 / shown.getFontMetrics(UIManager.getFont("ToolTip.font")).stringWidth("word "))));
			assertTrue(two.getPreferredSize().width < 220, "balanced width: " + two.getPreferredSize().width);
		} finally {
			UIManager.put("ToolTip.font", font);
		}
	}

	@Test
	void aCommandCanUseItsTooltipAsTheNameOrLeaveItOut() {
		Map<String, String> texts = Map.of("A.text", "Information", "A.tooltip", "Task Information", "A.screenTip", "tooltip",
			"B.text", "About", "B.tooltip", "About the application...", "B.screenTip", "name",
			"C.text", "Clear", "C.tooltip", "Empties the cells");
		KeyStroke f2 = KeyStroke.getKeyStroke(KeyEvent.VK_F2, SHIFT);
		assertEquals("<html><b>Task Information (Shift+F2)</b></html>", ShortcutHints.commandTip(texts::get, "A", f2));
		assertEquals("<html><b>About</b></html>", ShortcutHints.commandTip(texts::get, "B", null));
		assertEquals("<html><b>Clear</b><div style='margin-top:4px;'>Empties the cells</div></html>",
			ShortcutHints.commandTip(texts::get, "C", null));
	}

	@Test
	void prefersAMainKeyToTheKeypadWhateverTheLengthOfItsName() {
		KeyStroke hyphen = KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, ALT | SHIFT);
		InputMap shortcuts = new InputMap();
		shortcuts.put(hyphen, "Collapse");
		shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, ALT | SHIFT), "Collapse");
		assertEquals(hyphen, ShortcutHints.primary(shortcuts, "Collapse"));
	}

	/**
	 * "=" is Shift+"-" on a Japanese keyboard, and "-" hides the subtasks that "=" should show. "+" is Shift+";".
	 */
	@Test
	void japaneseAdvertisesThePlusKeyThatShowsSubtasks() {
		KeyStroke semicolon = KeyStroke.getKeyStroke(KeyEvent.VK_SEMICOLON, ALT | SHIFT);
		KeyStroke equals = KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, ALT | SHIFT);
		KeyStroke keypad = KeyStroke.getKeyStroke(KeyEvent.VK_ADD, ALT | SHIFT);
		InputMap shortcuts = new InputMap();
		shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_PLUS, CTRL), "Expand");
		shortcuts.put(equals, "Expand");
		shortcuts.put(keypad, "Expand");
		shortcuts.put(semicolon, "Expand");
		assertEquals(equals, ShortcutHints.primary(shortcuts, "Expand"));
		Locale.setDefault(Locale.JAPAN);
		assertEquals(semicolon, ShortcutHints.primary(shortcuts, "Expand"));
		assertEquals("Alt+Shift+プラス", ShortcutHints.describe(semicolon));
	}

	@Test
	void prefersTheKeyMicrosoftDocumentsOverAShorterOne() {
		KeyStroke indent = KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, ALT | SHIFT);
		KeyStroke automatic = KeyStroke.getKeyStroke(KeyEvent.VK_A, CTRL | SHIFT);
		InputMap shortcuts = new InputMap();
		shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_PERIOD, CTRL), "Indent");
		shortcuts.put(indent, "Indent");
		shortcuts.put(KeyStroke.getKeyStroke(KeyEvent.VK_M, CTRL | ALT), "Automatic");
		shortcuts.put(automatic, "Automatic");
		assertEquals(indent, ShortcutHints.primary(shortcuts, "Indent"));
		assertEquals(automatic, ShortcutHints.primary(shortcuts, "Automatic"));
	}

	@Test
	void picksTheSimplestKeyOfACommandRegardlessOfRegistrationOrder() {
		KeyStroke f5 = KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0);
		KeyStroke ctrlG = KeyStroke.getKeyStroke(KeyEvent.VK_G, CTRL);
		KeyStroke ctrlShiftP = KeyStroke.getKeyStroke(KeyEvent.VK_P, CTRL | SHIFT);
		KeyStroke shiftF2 = KeyStroke.getKeyStroke(KeyEvent.VK_F2, SHIFT);
		InputMap forward = new InputMap();
		forward.put(ctrlG, "GoTo");
		forward.put(f5, "GoTo");
		forward.put(ctrlShiftP, "Information");
		forward.put(shiftF2, "Information");
		InputMap reverse = new InputMap();
		reverse.put(shiftF2, "Information");
		reverse.put(ctrlShiftP, "Information");
		reverse.put(f5, "GoTo");
		reverse.put(ctrlG, "GoTo");

		for (InputMap shortcuts : new InputMap[] {forward, reverse}) {
			assertEquals(f5, ShortcutHints.primary(shortcuts, "GoTo"));
			assertEquals(shiftF2, ShortcutHints.primary(shortcuts, "Information"));
			assertNull(ShortcutHints.primary(shortcuts, "Unbound"));
		}
		assertNull(ShortcutHints.primary(null, "GoTo"));
		assertNull(ShortcutHints.primary(new InputMap(), "GoTo"));
	}
}
