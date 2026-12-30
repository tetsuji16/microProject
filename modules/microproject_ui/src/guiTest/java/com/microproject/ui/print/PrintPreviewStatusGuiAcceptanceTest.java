/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.awt.print.PageFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.print.PrintService;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JScrollPane;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.print.PrintSettings;
import com.microproject.ui.menu.MenuActionConstants;

/** What the print preview tells about the pages, and its settings panel. The window is laid out but never shown. */
class PrintPreviewStatusGuiAcceptanceTest {
	private PrintSettings original;
	private PrintPreviewFrame frame;

	@BeforeEach
	void open() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		PageMarginsGuiAcceptanceTest.onEventThread(() -> {
			original = (PrintSettings) PrintSettingsManager.getSettings().clone();
			PrintSettingsManager.saveSettings(
				PageMarginsGuiAcceptanceTest.settings(new PDFPrintService(), true, PageFormat.PORTRAIT), false);
			frame = PageMarginsGuiAcceptanceTest.document(new PrintService[0], null).getPrintPreviewFrame();
			return null;
		});
	}

	@AfterEach
	void close() throws Exception {
		PageMarginsGuiAcceptanceTest.onEventThread(() -> {
			if (frame != null) frame.dispose();
			if (original != null) PrintSettingsManager.saveSettings(original, false);
			return null;
		});
	}

	@Test
	void pageNumberFollowsTheShownPage() throws Exception {
		size(1440, 900);
		PageMarginsGuiAcceptanceTest.onEventThread(() -> {
			int pages = frame.document.getNumberOfPages();
			assertTrue(pages > 1, "the sample must have several pages");
			assertPage(1, pages);
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_FORWARD).actionPerformed(null);
			assertPage(2, pages);
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_LAST).actionPerformed(null);
			assertPage(pages, pages);
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_FIRST).actionPerformed(null);
			assertPage(1, pages);
			return null;
		});
	}

	@Test
	void pageOpensAsWideAsTheWindowUntilAZoomIsChosen() throws Exception {
		size(1440, 900);
		PageMarginsGuiAcceptanceTest.onEventThread(() -> {
			PageMarginsGuiAcceptanceTest.capture(frame, "print-preview-1440");
			double zoom = frame.getZoom();
			assertTrue(zoom > 1 && zoom <= 2, "zoom " + zoom);
			JScrollPane page = (JScrollPane) frame.getPagePanel().getParent().getParent();
			assertTrue(frame.getPagePanel().getPreferredSize().width <= page.getViewport().getWidth(), "the page is wider than the window");
			assertEquals(java.text.NumberFormat.getPercentInstance().format(zoom), label("printPreview.zoomStatus").getText());
			frame.getAction(MenuActionConstants.ACTION_PRINTPREVIEW_ZOOMRESET).actionPerformed(null);
			assertEquals(java.text.NumberFormat.getPercentInstance().format(1), label("printPreview.zoomStatus").getText());
			return null;
		});
		size(1300, 900);
		PageMarginsGuiAcceptanceTest.onEventThread(() -> {
			assertEquals(1.0, frame.getZoom(), "a chosen zoom must survive a new window size");
			return null;
		});
	}

	@ParameterizedTest
	@ValueSource(ints = { 1440, 1024 })
	void settingsNeedNoHorizontalScrollBar(int width) throws Exception {
		size(width, width == 1440 ? 900 : 640);
		PageMarginsGuiAcceptanceTest.onEventThread(() -> {
			PageMarginsGuiAcceptanceTest.capture(frame, "print-preview-settings-" + width);
			JScrollPane settings = (JScrollPane) frame.pageSetupComponent;
			assertFalse(settings.getHorizontalScrollBar().isVisible(), "horizontal scroll bar at width " + width);
			return null;
		});
	}

	@Test
	void everyPageButtonHasItsOwnTip() throws Exception {
		PageMarginsGuiAcceptanceTest.onEventThread(() -> {
			Set<String> tips = new HashSet<>();
			for (String id : List.of("First", "Back", "Forward", "Up", "Down", "Last")) {
				JComponent button = (JComponent) frame.menuManager.getToolBarFactory().getButtonsFromId("PrintPreview" + id).get(0);
				assertTrue(tips.add(button.getToolTipText()), id + " repeats the tip " + button.getToolTipText());
			}
			return null;
		});
	}

	@Test
	void proportionsTextBelongsToItsCheckBox() throws Exception {
		size(1440, 900);
		PageMarginsGuiAcceptanceTest.onEventThread(() -> {
			var box = frame.pageSetup.constrainProportions;
			String name = Locale.getDefault().getLanguage().equals("ja") ? "縦横比を固定する" : "Constrain proportions";
			assertEquals(name, box.getAccessibleContext().getAccessibleName());
			assertEquals(name, box.getText().replaceAll("<[^>]*>", ""));
			assertTrue(box.getWidth() >= box.getPreferredSize().width && box.getHeight() >= box.getPreferredSize().height, "the text is cut");
			boolean before = box.isSelected();
			int x = box.getWidth() - 12;
			for (int id : new int[] { MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED })
				box.dispatchEvent(new MouseEvent(box, id, System.currentTimeMillis(), 0, x, box.getHeight() / 2, 1, false, MouseEvent.BUTTON1));
			assertEquals(!before, box.isSelected(), "a click on the text must switch the check box");
			return null;
		});
	}

	private void size(int width, int height) throws Exception {
		PageMarginsGuiAcceptanceTest.onEventThread(() -> {
			frame.setExtendedState(java.awt.Frame.NORMAL);
			if (!frame.isDisplayable()) frame.pack();
			frame.setSize(width, height);
			frame.validate();
			return null;
		});
		for (int turn = 0; turn < 3; turn++) // the viewport reports its size in a later event
			PageMarginsGuiAcceptanceTest.onEventThread(() -> {
				frame.validate();
				return null;
			});
	}

	private void assertPage(int page, int pages) {
		String text = label("printPreview.pageStatus").getText();
		assertTrue(text.contains(page + " / " + pages), text);
	}

	private JLabel label(String name) {
		JLabel label = find(frame.getContentPane(), name);
		assertTrue(label != null, name + " is missing");
		return label;
	}

	private static JLabel find(Container root, String name) {
		for (Component child : root.getComponents()) {
			if (child instanceof JLabel label && name.equals(label.getName())) return label;
			if (child instanceof Container inner && find(inner, name) != null) return find(inner, name);
		}
		return null;
	}
}
