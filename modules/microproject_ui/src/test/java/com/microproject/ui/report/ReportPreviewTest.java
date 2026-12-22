/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.JLabel;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.render.ReportPrintable;

class ReportPreviewTest {

	@Test
	void pageNumberUsesTheEnglishText() {
		assertEquals("Page 1", pageLabels(Locale.ENGLISH).get(0));
	}

	@Test
	void pageNumberUsesTheJapaneseText() {
		assertEquals("\u30da\u30fc\u30b8 1", pageLabels(Locale.JAPANESE).get(0));
	}

	@Test
	void surroundingsFollowTheThemeAndThePaperStaysWhite() {
		Object previous = UIManager.get("Panel.background");
		Object previousBorder = UIManager.get("Component.borderColor");
		Color surface = new Color(0x2B2D30);
		Color border = new Color(0x5E6060);
		try {
			UIManager.put("Panel.background", surface);
			UIManager.put("Component.borderColor", border);
			ReportPrintable report = report();
			ReportPreview preview = new ReportPreview(report);
			JLabel label = labels(preview).get(0);
			Container page = label.getParent();
			page.setSize(page.getPreferredSize());
			page.doLayout();
			BufferedImage image = new BufferedImage(page.getWidth(), page.getHeight(), BufferedImage.TYPE_INT_RGB);
			Graphics2D graphics = image.createGraphics();
			try {
				page.paint(graphics);
			} finally {
				graphics.dispose();
			}
			PageFormat format = report.getPageFormat(0);
			assertEquals(surface.getRGB(), image.getRGB(2, 2), "margin");
			assertEquals(Color.WHITE.getRGB(), image.getRGB(14, 14), "paper");
			assertEquals(border.getRGB(), image.getRGB(11, 40), "page frame");
			assertEquals(border.getRGB(), image.getRGB(12 + (int) Math.round(format.getWidth()), 40), "page frame");
			assertEquals(surface.getRGB(), preview.getComponent(0) instanceof javax.swing.JScrollPane scroll
					? scroll.getViewport().getView().getBackground().getRGB() : 0, "page list");
		} finally {
			UIManager.put("Panel.background", previous);
			UIManager.put("Component.borderColor", previousBorder);
		}
	}

	private static List<String> pageLabels(Locale locale) {
		Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(locale);
			Messages.reset();
			return labels(new ReportPreview(report())).stream().map(JLabel::getText).toList();
		} finally {
			Locale.setDefault(previous);
			Messages.reset();
		}
	}

	private static List<JLabel> labels(Container root) {
		List<JLabel> found = new ArrayList<>();
		for (Component child : root.getComponents()) {
			if (child instanceof JLabel label && label.getParent().getParent() != null
					&& !(label.getText() == null || label.getText().isEmpty())) found.add(label);
			if (child instanceof Container container) found.addAll(labels(container));
		}
		return found;
	}

	private static ReportPrintable report() {
		Field field = new Field();
		field.setId("Field.name");
		field.setName("Name");
		field.setColumnWidth(100);
		return new ReportPrintable(new ReportModel("Task Information", List.of(field), List.of(List.of("Alpha")),
				new int[] { 400 }, -1, java.util.Collections.singletonList(null), "Plan", false, false, true));
	}
}
