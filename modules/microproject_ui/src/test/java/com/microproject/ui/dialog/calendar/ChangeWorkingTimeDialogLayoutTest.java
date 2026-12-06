/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog.calendar;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Locale;

import javax.swing.JButton;
import javax.swing.JComponent;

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
	private static final String MESSAGES = "<html><font color=\"blue\">caution</font> <font color=red>x</font>"
		+ " <font color=\"red\">not editable</font></html>";

	@Test
	void fixedMessageColorsAreReplacedOnlyInDarkMode() {
		boolean wasDark = FlatUiSupport.isDarkTheme();
		try {
			MicroProjectTheme.installLight();
			assertEquals(MESSAGES, ChangeWorkingTimeDialogBox.themedMessageHtml(MESSAGES));

			MicroProjectTheme.installDark();
			String dark = ChangeWorkingTimeDialogBox.themedMessageHtml(MESSAGES);
			assertFalse(dark.contains("blue") || dark.contains("red\"") || dark.contains("=red"), dark);
			Color background = FlatUiSupport.panelBackground();
			assertTrue(contrast(FlatUiSupport.accentColor(), background) >= 4.5, "caution text contrast");
			assertTrue(contrast(FlatUiSupport.errorForeground(), background) >= 4.5, "not-editable text contrast");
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
			}
		} finally {
			HeadlessDialogPanels.set(registry, "activeManager", originalManager);
			Locale.setDefault(original);
			Messages.reset();
		}
	}
}
