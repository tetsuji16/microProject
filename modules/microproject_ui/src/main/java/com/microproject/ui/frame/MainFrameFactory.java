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
package com.microproject.ui.frame;

import java.awt.Frame;
import java.awt.HeadlessException;

import com.microproject.util.Environment;

/**
 * Creates the single application main frame and remembers it for later lookups.
 */
public class MainFrameFactory {
	protected static Frame mainFrame;

	/** @return the main frame created by {@link #createMainFrame(String, String)}, or {@code null} before then */
	public static Frame getMainFrame(){
		return mainFrame;
	}

	/**
	 * Creates the ribbon or classic main frame, depending on the configured UI.
	 *
	 * @return the created frame, which also becomes the value of {@link #getMainFrame()}
	 */
	public static Frame createMainFrame(String name, String projectUrl) throws HeadlessException {
			mainFrame=Environment.isRibbonUI()? new MainRibbonFrame(name, projectUrl): new MainFrame(name, projectUrl);
			return mainFrame;
	}
}

