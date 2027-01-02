/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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

import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.ui.ribbon.RibbonCustomization;

@ResourceLock(Resources.LOCALE)
class CustomizationMnemonicTest {
	@ParameterizedTest
	@CsvSource({ "qaa, Д", "en, P", "ja, P" })
	void bothButtonsActivateOnAltAndUnderlineTheLabel(String tag, char letter) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Locale previous = Locale.getDefault();
			Locale display = Locale.getDefault(Locale.Category.DISPLAY);
			Locale format = Locale.getDefault(Locale.Category.FORMAT);
			try {
				Locale.setDefault(Locale.forLanguageTag(tag));
				JButton regular = CustomizeSupport.button("test", "ribbonTransfer.button",
					"ribbonTransfer.button.mnemonic", null);
				regular.setEnabled(true);
				JButton transfer = new CustomizationTransfer(RibbonCustomization::none, List::of,
					(ribbon, commands) -> {}).createButton("test");
				// Count the real Swing action without opening a popup on a headless worker.
				for (var listener : transfer.getActionListeners()) transfer.removeActionListener(listener);
				for (var button : List.of(regular, transfer)) {
					var calls = new AtomicInteger();
					button.addActionListener(event -> calls.incrementAndGet());
					int code = KeyEvent.getExtendedKeyCodeForChar(letter);
					for (boolean release : new boolean[] { false, true }) {
						var stroke = KeyStroke.getKeyStroke(code, InputEvent.ALT_DOWN_MASK, release);
						var binding = button.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(stroke);
						assertNotNull(binding, stroke.toString());
						assertTrue(SwingUtilities.notifyAction(button.getActionMap().get(binding), stroke,
							new KeyEvent(button, release ? KeyEvent.KEY_RELEASED : KeyEvent.KEY_PRESSED,
								0, InputEvent.ALT_DOWN_MASK, code, letter), button, InputEvent.ALT_DOWN_MASK));
					}
					assertEquals(1, calls.get());
					int index = button.getText().toUpperCase(Locale.ROOT).indexOf(letter);
					assertTrue(index >= 0);
					assertEquals(index, button.getDisplayedMnemonicIndex());
				}
			} finally {
				Locale.setDefault(previous);
				Locale.setDefault(Locale.Category.DISPLAY, display);
				Locale.setDefault(Locale.Category.FORMAT, format);
			}
		});
	}
}
