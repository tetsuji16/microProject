/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import java.awt.event.KeyEvent;
import java.util.Objects;

/**
 * Turns key events into the Alt key sequence: Alt pressed and released on its own starts
 * it, then letters and digits pick KeyTips and Escape steps back. Alt combined with another
 * key (a shortcut) never starts it. A Ctrl or Meta shortcut pressed while the sequence is
 * shown ends the sequence and still reaches the component, as in Office.
 */
final class RibbonKeyTipInput {
	private final RibbonKeyTipSession session;
	private boolean altDown;
	private boolean altAlone;
	// The final press can close the sequence before AWT delivers its typed and released events.
	private int consumedPress = KeyEvent.VK_UNDEFINED;

	RibbonKeyTipInput(RibbonKeyTipSession session) {
		this.session = Objects.requireNonNull(session);
	}

	/** Returns true when the event was used by the sequence and must not reach the component. */
	boolean dispatch(int eventId, int keyCode) {
		return dispatch(eventId, keyCode, 0);
	}

	/**
	 * Returns true when the event was used by the sequence and must not reach the component.
	 * {@code modifiersEx} is {@link KeyEvent#getModifiersEx()}.
	 */
	boolean dispatch(int eventId, int keyCode, int modifiersEx) {
		boolean shortcut = keyCode == KeyEvent.VK_CONTROL || keyCode == KeyEvent.VK_META
			|| (modifiersEx & (KeyEvent.CTRL_DOWN_MASK | KeyEvent.META_DOWN_MASK)) != 0;
		switch (eventId) {
			case KeyEvent.KEY_PRESSED -> {
				if (consumedPress == keyCode && keyCode != KeyEvent.VK_UNDEFINED && !shortcut) return true;
				consumedPress = KeyEvent.VK_UNDEFINED;
				if (shortcut) {
					altAlone = false;
					if (session.isActive()) {
						session.cancel();
					}
					return false;
				}
				if (keyCode == KeyEvent.VK_ALT) {
					if (!altDown) {
						altDown = true;
						altAlone = true;
					}
					return false;
				}
				if (keyCode == KeyEvent.VK_SHIFT) {
					return false;
				}
				altAlone = false;
				if (!session.isActive()) {
					return false;
				}
				if (keyCode == KeyEvent.VK_ESCAPE) {
					consumedPress = keyCode;
					session.back();
				} else if (isKeyTipKey(keyCode)) {
					consumedPress = keyCode;
					session.type((char) keyCode);
				} else {
					session.cancel();
					return false;
				}
				return true;
			}
			case KeyEvent.KEY_TYPED -> {
				return !shortcut && (consumedPress != KeyEvent.VK_UNDEFINED || session.isActive());
			}
			case KeyEvent.KEY_RELEASED -> {
				if (consumedPress == keyCode && keyCode != KeyEvent.VK_UNDEFINED) {
					consumedPress = KeyEvent.VK_UNDEFINED;
					return true;
				}
				if (keyCode == KeyEvent.VK_ALT) {
					boolean start = altDown && altAlone;
					altDown = false;
					altAlone = false;
					if (start) {
						session.toggle();
						return true;
					}
					return false;
				}
				return !shortcut && session.isActive();
			}
			default -> {
				return false;
			}
		}
	}

	/**
	 * Forgets the key whose typed and released events were still expected. Called when they can no longer
	 * arrive here, for example because the last KeyTip opened a dialog that received the release.
	 */
	void forgetPendingKey() {
		consumedPress = KeyEvent.VK_UNDEFINED;
	}

	private static boolean isKeyTipKey(int keyCode) {
		return keyCode >= KeyEvent.VK_A && keyCode <= KeyEvent.VK_Z || keyCode >= KeyEvent.VK_0 && keyCode <= KeyEvent.VK_9;
	}
}
