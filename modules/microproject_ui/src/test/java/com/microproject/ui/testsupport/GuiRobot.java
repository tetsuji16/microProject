/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import java.awt.AWTException;
import java.awt.Robot;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;

/** Robot input boundary that refuses to send input after desktop contention is observed. */
public final class GuiRobot extends Robot {
	private final KeyboardDispatch keyboard = new KeyboardDispatch(
		GuiDesktopSessionCoordinator::verifyDesktopBeforeRobotKeyPress, super::keyPress, super::keyRelease);

	public GuiRobot() throws AWTException {
		super();
	}

	@Override
	public void mouseMove(int x, int y) {
		verifyDesktopOwnership();
		super.mouseMove(x, y);
	}

	@Override
	public void mousePress(int buttons) {
		verifyDesktopOwnership();
		super.mousePress(buttons);
	}

	@Override
	public void mouseRelease(int buttons) {
		verifyDesktopOwnership();
		super.mouseRelease(buttons);
	}

	@Override
	public void mouseWheel(int wheelAmt) {
		verifyDesktopOwnership();
		super.mouseWheel(wheelAmt);
	}

	@Override
	public void keyPress(int keycode) {
		keyboard.press(keycode);
	}

	@Override
	public void keyRelease(int keycode) {
		keyboard.release(keycode);
	}

	/** Tracks only keys actually pressed by this Robot. A blocked chord must not leave Alt/Ctrl held. */
	static final class KeyboardDispatch {
		private final IntConsumer verify, press, release;
		private final Set<Integer> held = new LinkedHashSet<>();

		KeyboardDispatch(IntConsumer verify, IntConsumer press, IntConsumer release) {
			this.verify = verify;
			this.press = press;
			this.release = release;
		}

		synchronized void press(int key) {
			try {
				verify.accept(key);
				press.accept(key);
				held.add(key);
			} catch (RuntimeException failure) {
				for (int pressed : List.copyOf(held).reversed()) {
					try {
						release.accept(pressed);
						held.remove(pressed);
					} catch (RuntimeException cleanupFailure) { failure.addSuppressed(cleanupFailure); }
				}
				throw failure;
			}
		}

		synchronized void release(int key) {
			// A key-up for a key we own must run even if focus changed after the
			// press (including Enter closing the last dialog). It is cleanup,
			// not authorization to send another key to the new foreground.
			if (held.contains(key)) {
				release.accept(key);
				held.remove(key);
			}
		}
	}

	private static void verifyDesktopOwnership() {
		GuiDesktopSessionCoordinator.verifyDesktopBeforeRobotInput();
	}
}
