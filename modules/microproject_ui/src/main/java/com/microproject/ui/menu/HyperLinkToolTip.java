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
package com.microproject.ui.menu;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Point;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JToolTip;
import javax.swing.LookAndFeel;
import javax.swing.UIManager;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import javax.swing.plaf.ToolTipUI;
import javax.swing.text.html.HTMLDocument;

import com.microproject.ui.help.HelpUtil;
import com.microproject.util.BrowserControl;
 
/**
 * A tooltip that contains hyperlinks that are clickable.
 * Modified from a comment in this thread http://forum.java.sun.com/thread.jspa?threadID=592163&messageID=3095280
 * Note that a tooltip disappears when the mouse leaves the button. You must make sure to align the tooltip
 * directly touching the button to avoid this.
 * 
 */
public class HyperLinkToolTip extends JToolTip {
	private static final long serialVersionUID = 1L;
	private JEditorPane theEditorPane;
 
	public HyperLinkToolTip() {
		setLayout(new BorderLayout());
		LookAndFeel.installBorder(this, "ToolTip.border"); //$NON-NLS-1$
		LookAndFeel.installColors(this, "ToolTip.background", "ToolTip.foreground"); //$NON-NLS-1$ //$NON-NLS-2$
		theEditorPane = new JEditorPane();
		theEditorPane.setContentType("text/html"); //$NON-NLS-1$
		theEditorPane.setEditable(false);
		theEditorPane.setFocusable(false); // no text caret in a tooltip; links still react to the mouse
		applyToolTipLook();
		theEditorPane.addHyperlinkListener(new HyperlinkListener() {
			public void hyperlinkUpdate(HyperlinkEvent e) {
				if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
					BrowserControl.displayURL(e.getURL().toExternalForm());				}
			}
		});
		add(theEditorPane);
	}
 
	/** Gives the editor the font, colors and text inset of an ordinary tooltip. */
	private void applyToolTipLook() {
		setOpaque(true); // the editor is transparent, so the tooltip paints the background
		theEditorPane.setOpaque(false);
		// the same 3 pixels the Swing tooltip UI leaves beside its text, inside ToolTip.border
		theEditorPane.setBorder(BorderFactory.createEmptyBorder(0, 3, 0, 3));
		theEditorPane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
		theEditorPane.setFont(UIManager.getFont("ToolTip.font")); //$NON-NLS-1$
		theEditorPane.setForeground(UIManager.getColor("ToolTip.foreground")); //$NON-NLS-1$
		// not a UIResource, which a read-only editor would swap for its inactive background
		theEditorPane.setBackground(new Color(getBackground().getRGB()));
		Color link = UIManager.getColor("Component.linkColor"); //$NON-NLS-1$
		if (link != null)
			((HTMLDocument) theEditorPane.getDocument()).getStyleSheet()
					.addRule(String.format("a { color: #%06x; }", link.getRGB() & 0xffffff)); //$NON-NLS-1$
	}

	public void setTipText(String tipText) {
		theEditorPane.setText(tipText);
	}
 
	public void updateUI() {
		setUI(new ToolTipUI() {});
	}
	
	/** True when the tip is HTML and so needs the clickable tooltip. */
	public static boolean isHtmlTip(String tipText) {
		return tipText != null && tipText.startsWith("<html>");
	}

	/** The tip must touch the component, otherwise it disappears before its links can be clicked. */
	public static Point touchingLocation(JComponent component) {
		return new Point(0, component.getHeight() - 2);
	}

	public static JToolTip createFor(JComponent component) {
		JToolTip tip = new HyperLinkToolTip();
		tip.setComponent(component);
		return tip;
	}

	private static final String htmlPrefix = "<html><body>";//$NON-NLS-1$
	
	public static String helpTipText(String text,String helpLink, String demoLink, String docLink) {
		StringBuilder result = new StringBuilder();
		result.append(htmlPrefix); 
		result.append(text);
		if (docLink != null)
			result.append("<br><a href=\"").append(HelpUtil.getHelpURL(docLink)).append("\">") //$NON-NLS-1$ //$NON-NLS-2$
					.append(HelpUtil.helpTipLabel()).append("</a>"); //$NON-NLS-1$
		result.append("</body></html>"); //$NON-NLS-1$
		return result.toString();	
		
	}
	
	public static String extractTip(String htmlTip) {
		if (!htmlTip.startsWith(htmlPrefix)) // not built by helpTipText: return as-is
			return htmlTip;
		String t = htmlTip.substring(htmlPrefix.length());
		int tagStart = t.indexOf('<');
		if (tagStart < 0) // no closing tag: plain text after prefix
			return t;
		return t.substring(0, tagStart);
		
	}
 
}


