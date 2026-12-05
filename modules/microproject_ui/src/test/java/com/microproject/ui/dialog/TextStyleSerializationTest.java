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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import com.microproject.ui.dialog.CalendarViewSettings.TextStyle;
import com.microproject.ui.view.chart.ResourceGraphSettings;

class TextStyleSerializationTest {

	@Test
	void parseAndSerializeUseTheStoredSizeBoldForm() {
		assertEquals(new TextStyle(14, true), TextStyle.parse("14,true"));
		assertEquals(new TextStyle(9, false), TextStyle.parse(" 9 , false "));
		assertEquals("14,true", new TextStyle(14, true).serialize());
		assertEquals("0,false", TextStyle.DEFAULT.serialize());
	}

	@Test
	void parseClampsOutOfRangeSizesAndRejectsMalformedText() {
		assertEquals(TextStyle.MAX_SIZE, TextStyle.parse("500,true").size());
		assertEquals(0, TextStyle.parse("-5,true").size());
		assertNull(TextStyle.parse(null));
		assertNull(TextStyle.parse("12"));
		assertNull(TextStyle.parse("12,true,extra"));
		assertNull(TextStyle.parse("big,true"));
	}

	@Test
	void everyViewReadsOutOfRangeStoredSizesTheSameWay() {
		TimelineViewSettings timeline = new TimelineViewSettings();
		timeline.restoreSettings("text.LABEL=500,true\ntext.DATES=-3,false\n");
		assertEquals(new TextStyle(TextStyle.MAX_SIZE, true), timeline.getTextStyle(TimelineViewSettings.TextItem.LABEL));
		assertEquals(TextStyle.DEFAULT, timeline.getTextStyle(TimelineViewSettings.TextItem.DATES));

		TeamPlannerViewSettings planner = new TeamPlannerViewSettings();
		planner.restoreSettings("text=500,true\n");
		assertEquals(new TextStyle(TextStyle.MAX_SIZE, true), planner.getTextStyle());

		ResourceGraphSettings graph = new ResourceGraphSettings();
		graph.restoreSettings("text=500,true\n");
		assertEquals(new TextStyle(TextStyle.MAX_SIZE, true), graph.getTextStyle());

		CalendarViewSettings calendar = new CalendarViewSettings();
		calendar.restoreSettings("text.BAR_TEXT=500,true\n");
		assertEquals(new TextStyle(TextStyle.MAX_SIZE, true), calendar.getTextStyle(CalendarViewSettings.TextItem.BAR_TEXT));
	}

	@Test
	void storedFormRoundTripsUnchangedThroughEveryView() {
		String legacy = "text=18,true\n";
		TeamPlannerViewSettings planner = new TeamPlannerViewSettings();
		planner.restoreSettings(legacy);
		assertEquals("18,true", propertyOf(planner.saveSettings(), "text"));

		ResourceGraphSettings graph = new ResourceGraphSettings();
		graph.restoreSettings(legacy);
		assertEquals("18,true", propertyOf(graph.saveSettings(), "text"));

		TimelineViewSettings timeline = new TimelineViewSettings();
		timeline.restoreSettings("text.LABEL=18,true\n");
		assertEquals("18,true", propertyOf(timeline.saveSettings(), "text.LABEL"));

		CalendarViewSettings calendar = new CalendarViewSettings();
		calendar.restoreSettings("text.DAY_NUMBERS=18,true\n");
		assertEquals("18,true", propertyOf(calendar.saveSettings(), "text.DAY_NUMBERS"));
	}

	private static String propertyOf(String state, String key) {
		return ViewSettingsState.Codec.read(state).getProperty(key);
	}
}
