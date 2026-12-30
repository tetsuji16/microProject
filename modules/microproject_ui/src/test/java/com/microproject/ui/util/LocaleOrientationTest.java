/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.ComponentOrientation;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.schedule.ccpm.CriticalChainReportService;

@ResourceLock(Resources.LOCALE)
class LocaleOrientationTest {
	private static final String PRODUCT_LANGUAGES = "ar;cs;da;de;el;en;es;fa;fi;fr;gl;hi;it;ja;kh;km;ko;nl;pt;ru;sk;sv;ta;th;tr;uk;ur;vi;zh";
	private final Locale previous = Locale.getDefault();

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previous);
	}

	@Test
	void arabicPersianAndUrduAreTheOnlyRightToLeftProductLanguagesInBothRules() throws Exception {
		try (var configuration = getClass().getResourceAsStream("/com/microproject/configuration/configuration.xml")) {
			assertTrue(new String(configuration.readAllBytes(), StandardCharsets.UTF_8).contains("default;" + PRODUCT_LANGUAGES),
				"the product language list changed; review the writing direction of the new language");
		}
		for (String code : PRODUCT_LANGUAGES.split(";")) {
			boolean rightToLeft = Set.of("ar", "fa", "ur").contains(code);
			assertEquals(rightToLeft, !ComponentOrientation.getOrientation(Locale.forLanguageTag(code)).isLeftToRight(), code);
			assertEquals(rightToLeft, CriticalChainReportService.isRightToLeft(code), code);
		}
	}

	@Test
	void markedComponentsStayLeftToRightWhileTheirSiblingsFlip() {
		Locale.setDefault(Locale.forLanguageTag("ar-SA"));
		var root = new JPanel();
		var marked = new JPanel();
		var inside = new JLabel("x");
		marked.add(inside);
		LocaleOrientation.keepLeftToRight(marked);
		var sibling = new JLabel("y");
		root.add(marked);
		root.add(sibling);
		LocaleOrientation.follow(root);
		var later = new JLabel("z");
		marked.add(later);
		var laterSibling = new JLabel("w");
		root.add(laterSibling);

		assertTrue(marked.getComponentOrientation().isLeftToRight());
		assertTrue(inside.getComponentOrientation().isLeftToRight());
		assertTrue(later.getComponentOrientation().isLeftToRight());
		assertFalse(sibling.getComponentOrientation().isLeftToRight());
		assertFalse(laterSibling.getComponentOrientation().isLeftToRight());
	}

	@Test
	void aScrollPaneKeepsTheDirectionOfAViewThatArrivesLater() {
		Locale.setDefault(Locale.forLanguageTag("fa-IR"));
		var root = new JPanel();
		LocaleOrientation.follow(root);
		var scroll = new JScrollPane();
		root.add(scroll);
		assertFalse(scroll.getComponentOrientation().isLeftToRight());
		var view = new JPanel();
		LocaleOrientation.keepLeftToRight(view);
		scroll.setViewportView(view);

		assertTrue(scroll.getComponentOrientation().isLeftToRight());
		assertTrue(view.getComponentOrientation().isLeftToRight());
	}

	@Test
	void paintedCellsAndHeadersTakeTheTableDirection() {
		Locale.setDefault(Locale.forLanguageTag("ur-PK"));
		var table = new JTable(new DefaultTableModel(new Object[][] { { "a" } }, new Object[] { "h" }));
		var scroll = new JScrollPane(table);
		var root = new JPanel();
		root.add(scroll);
		LocaleOrientation.follow(root);
		var cell = table.getDefaultRenderer(Object.class).getTableCellRendererComponent(table, "a", false, false, 0, 0);
		assertTrue(cell.getComponentOrientation().isLeftToRight(), "not painted yet");
		var pane = (javax.swing.CellRendererPane) table.getComponent(0);
		pane.paintComponent(new java.awt.image.BufferedImage(20, 20, java.awt.image.BufferedImage.TYPE_INT_RGB).createGraphics(),
			cell, table, 0, 0, 20, 20, true);

		assertFalse(cell.getComponentOrientation().isLeftToRight());
	}

	@Test
	void numbersReadLeftToRightAtTheRightEdgeWhileArabicScriptStaysRightToLeft() throws Exception {
		for (String tag : new String[] { "ar-SA", "fa-IR" }) {
			Locale.setDefault(Locale.forLanguageTag(tag));
			javax.swing.SwingUtilities.invokeAndWait(() -> {
				var root = new JPanel();
				LocaleOrientation.follow(root);
				for (String value : new String[] { "-2d", "3.5 days", "-50%", "-$5.00", "12/21/26 8:00 AM" }) {
					var field = new javax.swing.JTextField(value);
					root.add(field);
					assertTrue(field.getComponentOrientation().isLeftToRight(), value);
					assertEquals(javax.swing.JTextField.TRAILING, field.getHorizontalAlignment(), value);
				}
				for (String value : new String[] { "", "-2 \u064a\u0648\u0645", "12/21/26 8:00 \u0635" }) {
					var field = new javax.swing.JTextField(value);
					root.add(field);
					assertFalse(field.getComponentOrientation().isLeftToRight(), value);
					assertEquals(javax.swing.JTextField.LEADING, field.getHorizontalAlignment(), value);
				}
			});
		}
	}

	@Test
	void aNumberTypedIntoAnEmptyFieldChangesItsDirection() throws Exception {
		Locale.setDefault(Locale.forLanguageTag("ar-SA"));
		var field = new javax.swing.JTextField();
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var root = new JPanel();
			root.add(field);
			LocaleOrientation.follow(root);
			field.setText("-2d");
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> assertTrue(field.getComponentOrientation().isLeftToRight()));
		javax.swing.SwingUtilities.invokeAndWait(() -> field.setText(""));
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			assertFalse(field.getComponentOrientation().isLeftToRight());
			assertEquals(javax.swing.JTextField.LEADING, field.getHorizontalAlignment());
		});
	}

	@Test
	void anOptionPaneTakesTheDirectionWhenItEntersItsDialog() throws Exception {
		Locale.setDefault(Locale.forLanguageTag("ar-SA"));
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			FlatLafSupport.ensureInitialized();
			var pane = new javax.swing.JOptionPane("x", javax.swing.JOptionPane.PLAIN_MESSAGE);
			new JPanel().add(pane);

			assertFalse(pane.getComponentOrientation().isLeftToRight());
			assertFalse(pane.getComponent(0).getComponentOrientation().isLeftToRight());
		});
	}

	@Test
	void aSplitPaneKeepsItsLeadingWidthOnTheRight() throws Exception {
		Locale.setDefault(Locale.forLanguageTag("ar-SA"));
		var leading = new JPanel();
		var split = new javax.swing.JSplitPane(javax.swing.JSplitPane.HORIZONTAL_SPLIT, leading, new JPanel());
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			split.setDividerLocation(120);
			LocaleOrientation.follow(split);
		});
		for (int width : new int[] { 600, 800 }) {
			javax.swing.SwingUtilities.invokeAndWait(() -> split.setSize(width, 100));
			javax.swing.SwingUtilities.invokeAndWait(() -> {
				split.doLayout();
				assertEquals(120, leading.getWidth(), "width " + width);
				assertEquals(width - split.getInsets().right, leading.getX() + leading.getWidth(), "width " + width);
			});
		}
	}

	@Test
	void formColumnsRunFromTheRight() {
		for (String tag : new String[] { "ar-SA", "en-US" }) {
			Locale.setDefault(Locale.forLanguageTag(tag));
			var form = new JPanel(new com.microproject.ui.layout.FormLayout("30px, 10px, 60px", "20px"));
			var label = new JPanel();
			var field = new JPanel();
			form.add(label, new com.microproject.ui.layout.CellConstraints().xy(1, 1));
			form.add(field, new com.microproject.ui.layout.CellConstraints().xy(3, 1));
			LocaleOrientation.follow(form);
			form.setSize(100, 20);
			form.doLayout();

			assertEquals(tag.startsWith("ar") ? 90 : 0, label.getX(), tag);
			assertEquals(tag.startsWith("ar") ? 50 : 40, field.getX(), tag);
		}
	}

	@Test
	void releaseReturnsContentToLeftToRight() {
		Locale.setDefault(Locale.forLanguageTag("ar-SA"));
		var root = new JPanel();
		var label = new JLabel("x");
		root.add(label);
		LocaleOrientation.follow(root);
		LocaleOrientation.release(root);
		var later = new JLabel("y");
		root.add(later);

		assertTrue(root.getComponentOrientation().isLeftToRight());
		assertTrue(label.getComponentOrientation().isLeftToRight());
		assertTrue(later.getComponentOrientation().isLeftToRight());
	}
}
