package com.microproject.ui.testsupport;

import java.util.HashMap;
import java.util.function.Supplier;

import com.microproject.ui.frame.ApplicationStartupFactory;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;

/** Starts named GUI fixtures from the test thread, with frame creation on the EDT. */
public final class StandaloneDesktopTestSupport {
	private StandaloneDesktopTestSupport() {
	}

	public static GraphicManager start(Supplier<MainRibbonFrame> frameFactory) {
		return new ApplicationStartupFactory(new HashMap<>()).startNewDesktopSession(frameFactory, false, () -> {});
	}
}
