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
package com.microproject.ui.help;

import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.event.KeyEvent;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.logging.Logger;

import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.table.JTableHeader;

import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.field.Field;
import com.microproject.util.BrowserControl;
import com.microproject.ui.util.UiLinkTargets;
import com.microproject.ui.i18n.UsabilityText;

public class HelpUtil implements KeyEventDispatcher {
	// A help topic belongs to its live control; the global F1 dispatcher must not own that control.
	private final Map<Component, String> map = Collections.synchronizedMap(new WeakHashMap<>());
	private static HelpUtil instance = null;
	private static final Logger logger = Logger.getLogger(HelpUtil.class.getName());
	private final ContextGesture gesture = new ContextGesture();
	public boolean noHelp = false;
	
	private synchronized static HelpUtil getInstance() {
		if (instance == null)
			instance = new HelpUtil();
		return instance;
	}
	private HelpUtil() {
		noHelp=false;
		if (noHelp) logger.info("no help");
		if (noHelp) return;
		var manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
		manager.addKeyEventDispatcher(this);
		manager.addPropertyChangeListener("activeWindow", event -> gesture.cancel());
		manager.addPropertyChangeListener("focusOwner", event -> gesture.cancel());
				
	}
	/** The text of the line that names the help of a control: the word for help and its key. */
	public static String helpTipLabel() {
		return UsabilityText.text("chrome.help", "Help") + " (F1)";
	}
	public static void addHelp(Component c, String address) {
		if (getInstance().noHelp) return;
		if (c instanceof JComponent && ((JComponent)c).getToolTipText() == null)
			((JComponent)c).setToolTipText(helpTipLabel());
		getInstance().map.put(c,address);
	}
	public static String getHelpURL(String address) {
		return UiLinkTargets.resolveHelpUrl(address);
	}
	public static void addDocHelp(Component c, String address) {
		addHelp(c,getHelpURL(address));
	}

	public static String findHelp(Component c) {
		if (getInstance().noHelp) return null;
		String result = null;
		while (c != null) {
			if ((result = getInstance().map.get(c)) != null)
				break;
			c = c.getParent();
		}
		return result;
	}
	public static boolean doHelp(Component c) {
		if (getInstance().noHelp) return false;
		String help = findHelp(c);
		if (help == null) return false;
		BrowserControl.displayURL(help);
		return true;
	}
	public static boolean doHelp() {
		String url = contextualHelpUrl();
		if (url == null) return false;
		BrowserControl.displayURL(url);
		return true;
	}

	private static String contextualHelpUrl() {
		if (getInstance().noHelp) return null;
		Point pointer = MouseInfo.getPointerInfo().getLocation();
		Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		while (owner != null && !(owner instanceof JDialog || owner instanceof Frame))
			owner = owner.getParent();
		if (!(owner instanceof Container container) || !owner.isShowing()) return null;
		Point location = owner.getLocationOnScreen();
		Component component = container.findComponentAt(pointer.x - location.x, pointer.y - location.y);
		if (component == null) component = owner;
		while (component != null) {
			if (component instanceof JTableHeader header && header.getTable() instanceof SpreadSheet sheet) {
				Point headerLocation = header.getLocationOnScreen();
				int column = header.columnAtPoint(new Point(pointer.x - headerLocation.x, pointer.y - headerLocation.y));
				if (column >= 0) {
					Field field = ((SpreadSheetModel)sheet.getModel()).getFieldInColumn(column + 1);
					if (field != null && field.getHelp() != null) return getHelpURL(field.getHelp());
				}
			}
			String url = getInstance().map.get(component);
			if (url != null) return url;
			component = component.getParent();
		}
		return null;
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		if (noHelp) {
			gesture.clear();
			return false;
		}
		return gesture.dispatch(event, KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner(),
			HelpUtil::contextualHelpUrl, BrowserControl::displayURL);
	}

	static final class ContextGesture {
		private Component owner;
		private String topic;
		private boolean suppressUntilRelease;

		void clear() {
			owner = null;
			topic = null;
			suppressUntilRelease = false;
		}

		void cancel() {
			suppressUntilRelease |= topic != null;
			owner = null;
			topic = null;
		}

		boolean dispatch(KeyEvent event, Component activeOwner, java.util.function.Supplier<String> resolve,
				java.util.function.Consumer<String> open) {
			int key = event.getKeyCode();
			if (key != KeyEvent.VK_F1) {
				if (event.getID() == KeyEvent.KEY_PRESSED && switch (key) {
					case KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_ALT,
						KeyEvent.VK_META, KeyEvent.VK_ALT_GRAPH -> true;
					default -> false;
				}) cancel();
				return false;
			}
			boolean plain = !event.isConsumed() && event.getModifiersEx() == 0;
			if (event.getID() == KeyEvent.KEY_RELEASED) {
				String pending = plain && owner == activeOwner ? topic : null;
				clear();
				if (pending == null) return false;
				event.consume();
				open.accept(pending);
				return true;
			}
			if (event.getID() != KeyEvent.KEY_PRESSED) return false;
			// Pass the whole modified chord through, even if bare F1 started first.
			if (!plain) {
				cancel();
				if (event.getModifiersEx() != 0) suppressUntilRelease = true;
				return false;
			}
			if (activeOwner == null) return false;
			if (owner != activeOwner) cancel();
			// After a canceled gesture an arriving bare down may still be native
			// repeat. Do not rearm until an observable up. If the operating system
			// routed up outside the app, the next tap only resets the cancellation.
			if (!suppressUntilRelease && topic == null) {
				topic = resolve.get();
				if (topic == null) return false;
				owner = activeOwner;
			}
			event.consume();
			return true;
		}
	}
}
