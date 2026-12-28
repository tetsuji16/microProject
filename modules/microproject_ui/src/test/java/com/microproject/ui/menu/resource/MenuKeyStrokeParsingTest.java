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
package com.microproject.ui.menu.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ListResourceBundle;
import java.util.Map;
import java.util.Properties;

import javax.swing.KeyStroke;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Resource accelerators must be parsed completely before binding a menu item. */
class MenuKeyStrokeParsingTest {
	private final MenuFactory factory = new MenuFactory(null);

	@Test
	void modifierWordsAndPlainKeysAreParsed() {
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK), factory.toKeyStroke("Ctrl+X"));
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.ALT_DOWN_MASK), factory.toKeyStroke("Alt+X"));
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.META_DOWN_MASK), factory.toKeyStroke("Meta+X"));
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.SHIFT_DOWN_MASK), factory.toKeyStroke("Shift+X"));
		assertNull(factory.toKeyStroke("x"));
		assertNull(factory.toKeyStroke("Cx"));
	}
	@ParameterizedTest
	@ValueSource(strings = {"Ctrl+Xjunk", "Ctrl+", "Ctrl+F1extra", "Ctrl++X",
			"Ctrl+Alt", "Ctrl+F13", "Ctrl+LEFTOVER", "Ctrl+X+Y", "F1", "Ctrl+ X"})
	void malformedResourceNeverBindsAnUnintendedKey(String value) {
		assertThrows(ResourceFormatException.class, () -> menu(value), value);
	}

	@Test
	void validFunctionAndArrowKeysBindThroughMenuCreation() {
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_F1, InputEvent.CTRL_DOWN_MASK), menu("Ctrl+F1").getAccelerator());
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_F10, InputEvent.ALT_DOWN_MASK), menu("Alt+F10").getAccelerator());
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK),
				menu("Ctrl+Alt+LEFT").getAccelerator());
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, InputEvent.SHIFT_DOWN_MASK | InputEvent.META_DOWN_MASK),
				menu("Shift+Meta+RIGHT").getAccelerator());
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_5, InputEvent.CTRL_DOWN_MASK), menu("Ctrl+5").getAccelerator());
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_F1, InputEvent.CTRL_DOWN_MASK), menu("cTrL+f1").getAccelerator());
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK), menu("Ctrl+Ctrl+X").getAccelerator());
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, InputEvent.CTRL_DOWN_MASK), menu("Ctrl+/").getAccelerator());
		assertEquals(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK), menu("Ctrl+ ").getAccelerator());
	}

	@Test
	void allExistingNativeResourceAcceleratorsRetainTheirBindings() throws Exception {
		Map<String, KeyStroke> expected = Map.ofEntries(
				Map.entry("Alt+F10", KeyStroke.getKeyStroke(KeyEvent.VK_F10, InputEvent.ALT_DOWN_MASK)),
				Map.entry("CTRL+K", KeyStroke.getKeyStroke(KeyEvent.VK_K, InputEvent.CTRL_DOWN_MASK)),
				Map.entry("Ctrl+A", KeyStroke.getKeyStroke(KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK)),
				Map.entry("Ctrl+C", KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK)),
				Map.entry("Ctrl+N", KeyStroke.getKeyStroke(KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK)),
				Map.entry("Ctrl+O", KeyStroke.getKeyStroke(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK)),
				Map.entry("Ctrl+P", KeyStroke.getKeyStroke(KeyEvent.VK_P, InputEvent.CTRL_DOWN_MASK)),
				Map.entry("Ctrl+S", KeyStroke.getKeyStroke(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK)),
				Map.entry("Ctrl+V", KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK)),
				Map.entry("Ctrl+X", KeyStroke.getKeyStroke(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK)),
				Map.entry("Ctrl+Y", KeyStroke.getKeyStroke(KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK)),
				Map.entry("Ctrl+Z", KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK)));
		for (String name : new String[]{"menu_ru.properties.1251", "menu_zh_CN.properties"}) {
			Properties properties = new Properties();
			String path = "/com/microproject/ui/menu/nativeCodePage/" + name;
			try (var input = getClass().getResourceAsStream(path)) {
				assertNotNull(input, path);
				properties.load(input);
			}
			var accelerators = properties.stringPropertyNames().stream()
					.filter(key -> key.endsWith(".accelerator")).toList();
			assertEquals(expected.size(), accelerators.size(), path);
			var observed = new java.util.HashSet<String>();
			for (String key : accelerators) {
				String value = properties.getProperty(key).strip();
				observed.add(value);
				assertNotNull(expected.get(value), key);
				assertEquals(expected.get(value), menu(value).getAccelerator(), key);
			}
			assertEquals(expected.keySet(), observed, path);
		}
	}

	private static javax.swing.JMenuItem menu(String accelerator) {
		var resources = new ListResourceBundle() {
			@Override protected Object[][] getContents() {
				return new Object[][]{{"Item.text", "Item"}, {"Item.accelerator", accelerator}};
			}
		};
		return new MenuFactory(null, resources).createJMenuItem("Item");
	}
}
