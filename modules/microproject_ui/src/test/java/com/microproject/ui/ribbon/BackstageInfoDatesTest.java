/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import javax.swing.JPanel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.EditOption;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuRibbonCommandSource;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.undo.DataFactoryUndoController;

/** Every date of File > Info is the day the sheet shows for the same value (#3262). */
@ResourceLock(Resources.LOCALE)
@ResourceLock(Resources.TIME_ZONE)
class BackstageInfoDatesTest {
	@Test
	void everyDateIsWrittenLikeTheSheetInEveryZone() throws Exception {
		TimeZone zone = TimeZone.getDefault();
		Locale locale = Locale.getDefault();
		DateFormat previous = EditOption.getInstance().getShortDateFormat();
		try {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("info-dates", undo), undo);
			project.initialize(false, false);
			NormalTask task = project.createScriptedTask();
			project.recalculate();
			task.saveCurrentToSnapshot(Integer.valueOf(0));
			project.setStatusDate(project.getStart());
			ModernRibbonPanel ribbon = ribbon();
			for (Locale current : List.of(Locale.JAPAN, Locale.US)) {
				for (String id : List.of("Asia/Tokyo", "GMT")) {
					Locale.setDefault(current);
					TimeZone.setDefault(TimeZone.getTimeZone(id));
					EditOption.getInstance().setShortDateFormat(GlobalPreferences.dateDisplayFormat(false, ""));
					List<String> expected = List.of(sheet(project.getStartDate()), sheet(project.getFinishDate()),
							sheet(project.getBaselineStart(0)) + " – " + sheet(project.getBaselineFinish(0)),
							sheet(project.getCurrentDate()), sheet(project.getStatusDate()));
					var shown = ribbon.currentBackstageProperties(project);
					for (int i = 0; i < expected.size(); i++)
						assertEquals(expected.get(i), shown.get(i).value(), current + " " + id + " " + shown.get(i));
				}
			}
		} finally {
			Locale.setDefault(locale);
			TimeZone.setDefault(zone);
			EditOption.getInstance().setShortDateFormat(previous);
		}
	}

	private static String sheet(long millis) {
		return EditOption.getInstance().getShortDateFormat().format(new Date(millis));
	}

	private static ModernRibbonPanel ribbon() {
		SwingRibbonFactory factory = new SwingRibbonFactory(
				new MenuRibbonCommandSource(new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(),
						MenuDefinitionSupport.ribbonBundles(Locale.ROOT))),
				MenuDefinitionSupport.ribbonBundles(Locale.ROOT));
		JPanel host = factory.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
		return (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
	}
}
