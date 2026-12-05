/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.editor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.KeyEvent;

import javax.swing.JTextField;

import org.junit.jupiter.api.Test;

class ConvertKeyTrackerTest {
	private final JTextField source = new JTextField();

	private KeyEvent key(int id, int code, int modifiers) {
		return new KeyEvent(source, id, 0L, modifiers, code, KeyEvent.CHAR_UNDEFINED);
	}

	@Test
	void aReleaseWhoseIdeConsumedThePressIsARequest() {
		ImeTextInputSupport.ConvertKeyTracker tracker = new ImeTextInputSupport.ConvertKeyTracker();
		assertTrue(tracker.releaseWithoutPress(key(KeyEvent.KEY_RELEASED, KeyEvent.VK_CONVERT, 0)));
	}

	@Test
	void aDeliveredPressIsNotRequestedAgainOnRelease() {
		ImeTextInputSupport.ConvertKeyTracker tracker = new ImeTextInputSupport.ConvertKeyTracker();
		assertFalse(tracker.releaseWithoutPress(key(KeyEvent.KEY_PRESSED, KeyEvent.VK_CONVERT, 0)));
		assertFalse(tracker.releaseWithoutPress(key(KeyEvent.KEY_RELEASED, KeyEvent.VK_CONVERT, 0)));
		// The next press-less release is a new request again.
		assertTrue(tracker.releaseWithoutPress(key(KeyEvent.KEY_RELEASED, KeyEvent.VK_CONVERT, 0)));
	}

	@Test
	void otherKeysAndModifiedConvertAreIgnored() {
		ImeTextInputSupport.ConvertKeyTracker tracker = new ImeTextInputSupport.ConvertKeyTracker();
		assertFalse(tracker.releaseWithoutPress(key(KeyEvent.KEY_RELEASED, KeyEvent.VK_ENTER, 0)));
		assertFalse(tracker.releaseWithoutPress(key(KeyEvent.KEY_RELEASED, KeyEvent.VK_CONVERT, KeyEvent.CTRL_DOWN_MASK)));
		assertFalse(tracker.releaseWithoutPress(null));
	}
}
