/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;

import javax.swing.AbstractButton;
import javax.swing.JComponent;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.undo.DataFactoryUndoController;

/** The Calendar view takes "today" from the user's clock, not from the zone schedule dates are read in (#3029). */
class CalendarTodayGuiAcceptanceTest {
	private static final int HEADER = 34;

	@Test
	void earlyMorningInJapanMarksTheLocalDay() throws Exception {
		assertOnlyMarked(calendar("2026-12-23T20:00:00Z", "Asia/Tokyo"), LocalDate.of(2026, 12, 24));
	}

	@Test
	void eveningInNewYorkMarksTheLocalDay() throws Exception {
		assertOnlyMarked(calendar("2026-12-24T01:00:00Z", "America/New_York"), LocalDate.of(2026, 12, 23));
	}

	@Test
	void newYearMorningInJapanOpensAndReturnsToJanuary() throws Exception {
		CalendarViewDialogBox calendar = calendar("2026-12-31T20:00:00Z", "Asia/Tokyo");
		assertOnlyMarked(calendar, LocalDate.of(2027, 1, 1));
		onEdt(() -> { button(calendar.getContentPane(), "common.previous").doClick(0); return null; });
		onEdt(() -> { button(calendar.getContentPane(), "common.previous").doClick(0); return null; });
		onEdt(() -> { button(calendar.getContentPane(), "common.today").doClick(0); return null; });
		assertOnlyMarked(calendar, LocalDate.of(2027, 1, 1));
	}

	private static CalendarViewDialogBox calendar(String instant, String zone) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Calendar view coverage.");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("calendar-today", undo), undo);
		project.initialize(false, false);
		return onEdt(() -> new CalendarViewDialogBox(null, project, Clock.fixed(Instant.parse(instant), ZoneId.of(zone))));
	}

	/** The month grid starts on the Monday on or before the first, so the marked cell also proves the month shown. */
	private static void assertOnlyMarked(CalendarViewDialogBox calendar, LocalDate expected) throws Exception {
		onEdt(() -> {
			JComponent canvas = find(calendar.getContentPane(), JComponent.class, "CalendarCanvas");
			canvas.setSize(canvas.getPreferredSize());
			BufferedImage image = new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_RGB);
			var graphics = image.createGraphics();
			try { canvas.paint(graphics); } finally { graphics.dispose(); }
			int width = canvas.getWidth() / 7;
			int height = (canvas.getHeight() - HEADER) / 6;
			LocalDate first = YearMonth.from(expected).atDay(1);
			LocalDate start = first.minusDays(first.getDayOfWeek().getValue() - 1L);
			int marked = 0;
			for (int index = 0; index < 42; index++) {
				int x = index % 7 * width + 1;
				int y = HEADER + index / 7 * height + height / 2;
				boolean today = image.getRGB(x, y) == (FlatUiSupport.errorForeground().getRGB() | 0xFF000000);
				if (today) marked++;
				assertEquals(start.plusDays(index).equals(expected), today, "frame around " + start.plusDays(index));
				if (index % 7 > 0) assertNotEquals(FlatUiSupport.borderColor().getRGB() | 0xFF000000,
					image.getRGB(index % 7 * width - 1, y), "thick grid line before " + start.plusDays(index));
			}
			assertEquals(1, marked);
			return null;
		});
	}

	private static AbstractButton button(Container root, String key) {
		AbstractButton[] match = new AbstractButton[1];
		collect(root, UsabilityStrings.text(key), match);
		assertTrue(match[0] != null, key);
		return match[0];
	}

	private static void collect(Container root, String text, AbstractButton[] match) {
		for (Component child : root.getComponents()) {
			if (child instanceof AbstractButton button && text.equals(button.getText())) match[0] = button;
			if (child instanceof Container container) collect(container, text, match);
		}
	}

	private static <T extends Component> T find(Container root, Class<T> type, String simpleName) {
		for (Component child : root.getComponents()) {
			if (child.getClass().getSimpleName().equals(simpleName)) return type.cast(child);
			if (child instanceof Container container) {
				T found = find(container, type, simpleName);
				if (found != null) return found;
			}
		}
		return null;
	}
}
