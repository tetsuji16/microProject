/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog.calendar;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Container;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Locale;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JTextArea;

import org.junit.jupiter.api.Test;

import com.microproject.contrib.calendar.ContribIntervals;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.i18n.Messages;
import com.microproject.ui.testsupport.HeadlessDialogPanels;
import com.microproject.ui.testsupport.HeadlessLayoutAssertions;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.FlatUiSupport;

class ChangeWorkingTimeDialogLayoutTest {
	@Test
	void notesAreReadableInBothThemes() {
		boolean wasDark = FlatUiSupport.isDarkTheme();
		try {
			for (Runnable theme : java.util.List.<Runnable>of(MicroProjectTheme::installLight, MicroProjectTheme::installDark)) {
				theme.run();
				Color background = FlatUiSupport.panelBackground();
				assertTrue(contrast(ChangeWorkingTimeDialogBox.createNote("ChangeWorkingTimeDialogBox.ModificationMessage", FlatUiSupport::accentColor).getForeground(), background) >= 4.5, "caution text contrast");
				assertTrue(contrast(ChangeWorkingTimeDialogBox.createNote("ChangeWorkingTimeDialogBox.NotEdiableMessage", FlatUiSupport::errorForeground).getForeground(), background) >= 4.5, "not-editable text contrast");
			}
		} finally {
			if (wasDark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
		}
	}

	private static double contrast(Color a, Color b) {
		double la = luminance(a);
		double lb = luminance(b);
		return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
	}

	private static double luminance(Color c) {
		double[] v = { c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0 };
		for (int i = 0; i < 3; i++)
			v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
		return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
	}

	@Test
	void bodyKeepsLocalizedTextControlsAtPreferredHeight() throws Exception {
		Locale original = Locale.getDefault();
		Object registry = HeadlessDialogPanels.getStatic(GraphicManager.class, "MANAGER_REGISTRY");
		Object originalManager = HeadlessDialogPanels.get(registry, "activeManager");
		GraphicManager manager = HeadlessDialogPanels.allocate(GraphicManager.class);
		HeadlessDialogPanels.set(registry, "activeManager", manager);
		try {
			for (Locale locale : new Locale[] { Locale.ENGLISH, Locale.JAPANESE }) {
				Locale.setDefault(locale);
				Messages.reset();
				WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
				ChangeWorkingTimeDialogBox dialog = HeadlessDialogPanels.allocate(ChangeWorkingTimeDialogBox.class);
				ChangeWorkingTimeDialogBox.Form form = new ChangeWorkingTimeDialogBox.Form();
				form.setCalendar(calendar);
				HeadlessDialogPanels.set(dialog, "form", form);
				HeadlessDialogPanels.set(dialog, "projectCalendars", new ArrayList<>(java.util.List.of(calendar)));
				HeadlessDialogPanels.set(dialog, "documentCalendars", new ArrayList<>());
				HeadlessDialogPanels.set(dialog, "defaultWorkingHours", WorkingHours.getDefault());
				HeadlessDialogPanels.set(dialog, "lastSelection", new ContribIntervals());
				HeadlessDialogPanels.set(dialog, "lastWeekSelection", new boolean[7]);
				HeadlessDialogPanels.set(dialog, "stagedCalendars", new IdentityHashMap<>());
				HeadlessDialogPanels.set(dialog, "newCalendar", new JButton());
				JComponent panel = dialog.createContentPanel();
				panel.setSize(panel.getPreferredSize());
				assertDoesNotThrow(() -> HeadlessLayoutAssertions.assertTextControlsAtPreferredHeight(panel,
					"Change Working Time dialog locale=" + locale));
				for (JTextArea note : new JTextArea[] { dialog.notEditable, dialog.caution }) {
					dialog.notEditable.setVisible(note == dialog.notEditable);
					dialog.caution.setVisible(note == dialog.caution);
					Container settings = note.getParent();
					settings.setSize(settings.getPreferredSize());
					settings.doLayout();
					assertEquals(settings.getComponent(0).getX(), note.getX(), locale + ": left edge");
					assertTrue(note.getWidth() >= settings.getWidth() * 0.95, locale + ": " + note.getWidth() + " of " + settings.getWidth());
					int lines = (int) Math.ceil(note.getFontMetrics(note.getFont()).stringWidth(note.getText()) / (double) note.getWidth());
					assertTrue(note.getHeight() >= lines * note.getFontMetrics(note.getFont()).getHeight(), locale + ": the text is cut");
				}
			}
		} finally {
			HeadlessDialogPanels.set(registry, "activeManager", originalManager);
			Locale.setDefault(original);
			Messages.reset();
		}
	}
}
