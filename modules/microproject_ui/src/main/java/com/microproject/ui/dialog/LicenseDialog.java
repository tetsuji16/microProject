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
package com.microproject.ui.dialog;

import java.awt.Dialog;
import java.awt.Frame;
import java.net.URL;

import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.UIManager;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.Document;
import javax.swing.text.html.HTMLEditorKit;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.FormLayout;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.util.BrowserControl;
import com.microproject.ui.util.FlatUiSupport;

public final class LicenseDialog extends AbstractDialog {
	private static final long serialVersionUID = 1L;
	JEditorPane license = null;
	JEditorPane thirdParty = null;
	private boolean init = false;
	public static void showDialog(Frame owner) {
		LicenseDialog dlg = new LicenseDialog(owner);
		dlg.doModal();
	}
	static void showDialogForHelp(Dialog owner) {
		LicenseDialog dlg = new LicenseDialog(owner);
		dlg.doModal();
	}

	private LicenseDialog(Frame owner) {
		super(owner, buildDialogTitle(
			Messages.getContextString("Text.ApplicationTitle"),
			Messages.getString("LicenseDialog.License")), true); //$NON-NLS-1$ //$NON-NLS-2$
	}
	private LicenseDialog(Dialog owner) {
		super(owner, buildDialogTitle(
			Messages.getContextString("Text.ApplicationTitle"),
			Messages.getString("LicenseDialog.License")), Dialog.ModalityType.APPLICATION_MODAL);
	}

	static String buildDialogTitle(String applicationTitle, String licenseTitle) {
		if (licenseTitle == null || licenseTitle.isBlank()) {
			return applicationTitle;
		}
		if (applicationTitle == null || applicationTitle.isBlank()
				|| licenseTitle.regionMatches(true, 0, applicationTitle, 0, applicationTitle.length())) {
			return licenseTitle;
		}
		return applicationTitle + " " + licenseTitle;
	}

	public static URL resolveThirdPartyLicenseUrl() {
		return com.microproject.ui.util.UiLinkTargets.bundledThirdPartyLicenseUrl();
	}


	static JEditorPane createEditorPane(URL url) {
		JEditorPane pane = null;
		try {
			pane = new JEditorPane();
			configureReadableHtml(pane);
			loadBeforeDisplay(pane);
			pane.setPage(url);
		} catch (Exception e) {
			Alert.error(Messages.getString("LicenseDialog.CouldNotLoadLater")); //$NON-NLS-1$
		}
		pane.setEditable(false);
		pane.setAutoscrolls(true);
		pane.addHyperlinkListener(new HyperlinkListener(){
			public void hyperlinkUpdate(HyperlinkEvent e) {
				if (e.getEventType()== HyperlinkEvent.EventType.ACTIVATED)
					BrowserControl.displayURL(e.getURL().toExternalForm());
			}});
		return pane;
	}

	/**
	 * Makes setPage finish loading before the pane shows the page. By default an HTML page is
	 * shown empty and filled from a background thread. The views can miss that text and then
	 * stay blank, although the document is complete (#2961). The license pages are small and bundled.
	 */
	private static void loadBeforeDisplay(JEditorPane pane) {
		pane.setEditorKitForContentType("text/html", new HTMLEditorKit() { //$NON-NLS-1$
			private static final long serialVersionUID = 1L;

			@Override
			public Document createDefaultDocument() {
				Document document = super.createDefaultDocument();
				if (document instanceof AbstractDocument loaded)
					loaded.setAsynchronousLoadPriority(-1);
				return document;
			}
		});
	}

	static void configureReadableHtml(JEditorPane pane) {
		pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
		pane.setFont(UIManager.getFont("Label.font"));
	}
	protected void initComponents() {
		if (init)
			return;
		init = true;
		license = createEditorPane(getClass().getClassLoader().getResource("license/index.html")); //$NON-NLS-1$
		thirdParty = createEditorPane(resolveThirdPartyLicenseUrl()); //$NON-NLS-1$
		
		super.initComponents();
	}


	// Building *************************************************************

	/**
	 * Builds the panel. Initializes and configures components first, then
	 * creates a FormLayout, configures the layout, creates a builder, sets a
	 * border, and finally adds the components.
	 *
	 * @return the built panel
	 */

	public JComponent createContentPanel() {
		return createTabbedContent(license, thirdParty);
	}

	static JComponent createTabbedContent(JEditorPane license, JEditorPane thirdParty) {
		FormLayout layout = new FormLayout("700px:grow", // cols //$NON-NLS-1$
				"fill:600px:grow"); // rows, the tabbed text view fills the row and absorbs resize (#724, #2920) //$NON-NLS-1$

		// Create a builder that assists in adding components to the container.
		// Wrap the panel with a standardized border.
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		JTabbedPane tabbed= new JTabbedPane();
		FlatUiSupport.styleTabbedPane(tabbed);
		tabbed.addTab(Messages.getString("LicenseDialog.License"),new JScrollPane(license));
		tabbed.addTab(Messages.getString("LicenseDialog.ThirdParty"),new JScrollPane(thirdParty));
		builder.append(tabbed);

		JComponent result =  builder.getPanel();
		return result;
	}


}

