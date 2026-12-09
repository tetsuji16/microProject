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
package com.microproject.ui.view.gantt;

import java.util.HashMap;
import java.util.Locale;

import com.microproject.ui.frame.ApplicationStartupFactory;
import com.microproject.ui.frame.MainFrameFactory;
import com.microproject.preference.ConfigurationFile;
import com.microproject.preference.GlobalPreferences;
import com.microproject.i18n.Messages;
import com.microproject.util.Environment;
import com.microproject.ui.util.FlatLafSupport;

/**
 *
 */
@SuppressWarnings("unchecked")
public class Main {
	public static void main(String[] args) {
		startDesktop(args, () -> {});
	}

	/** Called by the packaged launcher on its non-EDT startup coordinator. */
	public static void startDesktop(String[] args, Runnable configurationReady) {
		System.setProperty("apple.awt.application.name","microProject");
		System.setProperty("apple.laf.useScreenMenuBar","true");
		Locale.setDefault(ConfigurationFile.getLocale());
		new GlobalPreferences().applyFormatPreferences();
		HashMap<String, Object> opts = ApplicationStartupFactory.extractOpts(args);
		Environment.setNewLook(true);
		ApplicationStartupFactory startupFactory = new ApplicationStartupFactory(opts);
		startupFactory.startNewDesktopSession(() -> {
			FlatLafSupport.ensureInitialized();
			startupFactory.applyStartupFont();
			return MainFrameFactory.createMainFrame(Messages.getContextString("Text.ApplicationTitle"), null);
		}, true, configurationReady);
	}
}
