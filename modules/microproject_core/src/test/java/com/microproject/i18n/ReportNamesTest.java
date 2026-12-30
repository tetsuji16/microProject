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
package com.microproject.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.configuration.ReportDefinition;

/** Reports are shown under a translated name and keep the stored name that saved views refer to (#3113). */
class ReportNamesTest {
	@Test
	void everyReportHasATranslatedNameAndKeepsItsStoredName() {
		List<ReportDefinition> reports = Stream.of(Dictionary.getAll(ReportDefinition.CATEGORY)).map(ReportDefinition.class::cast).toList();
		assertEquals(List.of("Project Details", "Resource Cost Breakdown", "Resource Information", "Task Information", "Who Does What"),
			reports.stream().map(ReportDefinition::getName).toList());
		assertEquals(reports.stream().map(ReportNamesTest::key).map(Messages::getString).toList(),
			reports.stream().map(ReportDefinition::toString).toList());
		ResourceBundle german = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.GERMAN);
		assertEquals("Aufschlüsselung der Ressourcenkosten", german.getString(key(reports.get(1))));
		ResourceBundle japanese = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.JAPANESE,
			ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
		assertEquals(List.of("プロジェクトの詳細", "リソース費用の内訳", "リソース情報", "タスク情報", "担当者と作業"),
			reports.stream().map(ReportNamesTest::key).map(japanese::getString).toList());
	}

	@Test
	void aReportWithoutATranslationShowsItsStoredName() {
		ReportDefinition report = new ReportDefinition();
		report.setName("Own report");
		assertEquals("Own report", report.getDisplayName());
	}

	private static String key(ReportDefinition report) {
		return "Report.name." + report.getName().replace(" ", "");
	}
}
