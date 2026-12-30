/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.ribbon.RibbonCustomization;

class CustomizationMnemonicTest {
	@Test
	void shippedSwedishResetUsesExtendedKeyAndActivatesExactlyOnce() throws Exception {
		withLocale(Locale.forLanguageTag("sv"), () -> {
			var activated = new AtomicInteger();
			JButton button = CustomizeSupport.button("reset", "customize.reset", "customize.reset.mnemonic",
				event -> activated.incrementAndGet());
			assertEquals("Återställ", button.getText());
			button.setEnabled(true);
			activateWithAlt(button, 'Å', 0, activated);
		});
	}

	@Test
	void normalCustomizationButtonAcceptsExtendedCyrillicKey() throws Exception {
		withLocale(Locale.forLanguageTag("zxx"), () -> {
			var actionCount = new AtomicInteger();
			JButton normal = CustomizeSupport.button("reset", "customize.reset", "customize.reset.mnemonic",
				event -> actionCount.incrementAndGet());
			assertEquals("Действие", normal.getText());
			normal.setEnabled(true);
			activateWithAlt(normal, 'д', 0, actionCount);
		});
	}

	@Test
	void transferDropdownAcceptsExtendedGermanKey() throws Exception {
		withLocale(Locale.forLanguageTag("zxx"), () -> {
			JButton transfer = new CustomizationTransfer(RibbonCustomization::none, List::of, (a, b) -> { })
				.createButton("fixture");
			assertEquals("Öffnen ▾", transfer.getText());
			var menuActivation = new AtomicInteger();
			// The production popup handler requires a showing window; this observer
			// verifies the real button's action event through its installed LAF key binding.
			transfer.addActionListener(event -> menuActivation.incrementAndGet());
			activateWithAlt(transfer, 'ö', 0, menuActivation);
		});
	}

	@Test
	void existingAsciiAndJapaneseParenthesizedAccessKeysStillWork() throws Exception {
		for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN, Locale.JAPANESE)) {
			withLocale(locale, () -> {
				var count = new AtomicInteger();
				JButton button = CustomizeSupport.button("add", "customize.add", "customize.add.mnemonic",
					event -> count.incrementAndGet());
				button.setEnabled(true);
				activateWithAlt(button, 'A', button.getText().toUpperCase(Locale.ROOT).indexOf('A'), count);

				JButton transfer = new CustomizationTransfer(RibbonCustomization::none, List::of, (a, b) -> { })
					.createButton("fixture");
				var transferCount = new AtomicInteger();
				transfer.addActionListener(event -> transferCount.incrementAndGet());
				activateWithAlt(transfer, 'P', transfer.getText().toUpperCase(Locale.ROOT).indexOf('P'), transferCount);
			});
		}
	}

	@Test
	void unsupportedOrMalformedAccessKeyDoesNotLeaveAStaleBinding() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JButton button = new JButton("Act");
			for (String invalid : List.of("", "AB", " ", "\u0301", "😀")) {
				button.setMnemonic(KeyEvent.VK_A);
				CustomizeSupport.applyMnemonic(button, invalid);
				assertEquals(KeyEvent.VK_UNDEFINED, button.getMnemonic(), invalid);
				assertEquals(-1, button.getDisplayedMnemonicIndex(), invalid);
				assertNull(button.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
					.get(KeyStroke.getKeyStroke(KeyEvent.VK_A, InputEvent.ALT_DOWN_MASK)), invalid);
			}
		});
	}

	private static void activateWithAlt(JButton button, int character, int index, AtomicInteger events) {
		int keyCode = KeyEvent.getExtendedKeyCodeForChar(character);
		assertTrue(keyCode != KeyEvent.VK_UNDEFINED);
		assertEquals(keyCode, button.getMnemonic());
		assertEquals(index, button.getDisplayedMnemonicIndex());
		for (boolean release : List.of(false, true)) {
			KeyStroke stroke = KeyStroke.getKeyStroke(keyCode, InputEvent.ALT_DOWN_MASK, release);
			Object actionKey = button.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(stroke);
			assertNotNull(actionKey, stroke.toString());
			var action = button.getActionMap().get(actionKey);
			assertNotNull(action, stroke.toString());
			KeyEvent event = new KeyEvent(button, release ? KeyEvent.KEY_RELEASED : KeyEvent.KEY_PRESSED,
				1L, InputEvent.ALT_DOWN_MASK, keyCode, KeyEvent.CHAR_UNDEFINED);
			assertTrue(SwingUtilities.notifyAction(action, stroke, event, button, event.getModifiersEx()));
			assertEquals(release ? 1 : 0, events.get());
		}
	}

	private static void withLocale(Locale locale, Runnable body) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Locale original = Locale.getDefault();
			Locale display = Locale.getDefault(Locale.Category.DISPLAY);
			Locale format = Locale.getDefault(Locale.Category.FORMAT);
			try {
				Locale.setDefault(locale);
				body.run();
			} finally {
				Locale.setDefault(original);
				Locale.setDefault(Locale.Category.DISPLAY, display);
				Locale.setDefault(Locale.Category.FORMAT, format);
			}
		});
	}
}
