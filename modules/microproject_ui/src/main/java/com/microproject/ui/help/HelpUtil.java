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
import java.util.HashMap;
import java.util.logging.Logger;

import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.table.JTableHeader;

import com.microproject.ui.view.IconManager;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.field.Field;
import com.microproject.util.BrowserControl;
import com.microproject.ui.util.UiLinkTargets;

public class HelpUtil implements KeyEventDispatcher {
	private  HashMap<Component,String> map = new HashMap<>();
	private static HelpUtil instance = null;
	private static final Logger logger = Logger.getLogger(HelpUtil.class.getName());
	private boolean contextualF1Held;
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
		var focus = KeyboardFocusManager.getCurrentKeyboardFocusManager();
		focus.addKeyEventDispatcher(this);
		// A release can go to a different application after the browser opens.
		focus.addPropertyChangeListener("activeWindow", event -> contextualF1Held = false);
				
	}
	public static String helpTipImg = "<img src=\"" + IconManager.class.getResource("/toolbarButtonGraphics/general/Information16.gif")
	+ "\"> F1";
	// a tooltip with a help icon and F1
	public static String helpTipHtml = "<html><img src=\"" + IconManager.class.getResource("/toolbarButtonGraphics/general/Information16.gif")
	+ "\"> F1</html>";
	public static void addHelp(Component c, String address) {
		if (getInstance().noHelp) return;
		if (c instanceof JComponent && ((JComponent)c).getToolTipText() == null)
			((JComponent)c).setToolTipText(helpTipHtml);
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
		if (getInstance().noHelp) return false;
		Point pt = MouseInfo.getPointerInfo().getLocation();
		Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();

		while (owner != null) { // get dialog or frame which is focus owner
			if (owner instanceof JDialog || owner instanceof Frame) {
				break;
			}
			owner = owner.getParent();
		}
		// Get component at point
		Component c = null;
		if (owner == null || !owner.isShowing()) return false;
		Point loc = owner.getLocationOnScreen();
		Point offsetPoint = new Point(pt.x- loc.x, pt.y-loc.y);
		c = ((Container)owner).findComponentAt(offsetPoint);

		if (c == null)
			c = owner;
		
		// do help for most detailed item
		while(c != null) {
			if (c instanceof JTableHeader th) { // if clicked on row header, see if there is help for the field
				loc = c.getLocationOnScreen();
				offsetPoint = new Point(pt.x- loc.x, pt.y-loc.y);	
				int col =  th.columnAtPoint(offsetPoint);
				SpreadSheet ss = (SpreadSheet)th.getTable();
				Field f = ((SpreadSheetModel)ss.getModel()).getFieldInColumn(col+1);
				if (f.getHelp()!=null) {
					BrowserControl.displayURL(getHelpURL(f.getHelp()));
					return true;
				}
			}
			if (doHelp(c)) 
				return true;
			c = c.getParent();
		}
		return false;

	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent e) {
		if (e.getKeyCode() != KeyEvent.VK_F1) return false;
		if (e.getID() == KeyEvent.KEY_RELEASED) {
			contextualF1Held = false;
			return false;
		}
		// Let Swing dispatch Ctrl+F1 to ribbon visibility, and preserve other chords.
		if (noHelp || e.getID() != KeyEvent.KEY_PRESSED || e.isConsumed() || e.getModifiersEx() != 0)
			return false;
		if (!contextualF1Held) {
			contextualF1Held = true;
			if (!doHelp()) {
				contextualF1Held = false;
				return false;
			}
		}
		e.consume();
		return true;
	}
}
