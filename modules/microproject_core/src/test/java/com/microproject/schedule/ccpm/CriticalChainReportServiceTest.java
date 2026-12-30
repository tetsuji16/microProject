/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CriticalChainReportServiceTest {

	@Test
	void csvQuotesValuesContainingComma() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		history.add(new CriticalChainBufferHistory.Point(Instant.now(), "actor1", "Actor, Name", 50.0, 30.0, "GREEN", "baseline1"));
		String csv = new CriticalChainReportService().toCsv(history);
		assertTrue(csv.contains("\"Actor, Name\""), "Actor name with comma should be quoted: " + csv);
	}

	@Test
	void csvQuotesValuesContainingDoubleQuote() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		history.add(new CriticalChainBufferHistory.Point(Instant.now(), "actor1", "Actor \"Quote\" Name", 50.0, 30.0, "GREEN", "baseline1"));
		String csv = new CriticalChainReportService().toCsv(history);
		assertTrue(csv.contains("\"Actor \"\"Quote\"\" Name\""), "Actor name with double quote should be escaped: " + csv);
	}

	@Test
	void csvQuotesValuesContainingCr() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		history.add(new CriticalChainBufferHistory.Point(Instant.now(), "actor1", "Actor\rName", 50.0, 30.0, "GREEN", "baseline1"));
		String csv = new CriticalChainReportService().toCsv(history);
		assertTrue(csv.contains("\"Actor\rName\""), "Actor name with CR should be quoted: " + csv);
	}

	@Test
	void csvQuotesValuesContainingLf() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		history.add(new CriticalChainBufferHistory.Point(Instant.now(), "actor1", "Actor\nName", 50.0, 30.0, "GREEN", "baseline1"));
		String csv = new CriticalChainReportService().toCsv(history);
		assertTrue(csv.contains("\"Actor\nName\""), "Actor name with LF should be quoted: " + csv);
	}

	@Test
	void csvDoesNotQuoteSimpleValues() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		history.add(new CriticalChainBufferHistory.Point(Instant.now(), "actor1", "Actor Name", 50.0, 30.0, "GREEN", "baseline1"));
		String csv = new CriticalChainReportService().toCsv(history);
		assertTrue(csv.contains("Actor Name"), "Simple actor name should not be quoted: " + csv);
		assertTrue(!csv.contains("\"Actor Name\""), "Simple actor name should not be double-quoted: " + csv);
	}

	@Test
	void htmlWithJapaneseReportTextContainsJapaneseHeadings() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		history.add(new CriticalChainBufferHistory.Point(Instant.now(), "actor1", "担当者", 50.0, 30.0, "GREEN", "baseline1"));

		CriticalChainService.Analysis analysis = createMinimalAnalysis();
		CriticalChainReportService.ReportText jaText = new CriticalChainReportService.ReportText(
			"ja", "CCPM レポート", "観測履歴", "観測日時", "担当者", "進捗率 %", "消費率 %", "ゾーン",
			"現在のバッファ", "計画", "消費", "残り", "状態", "現在の分析はありません。",
			"プロジェクトバッファ", "フィーディングバッファ", "リソースバッファ",
			"安全", "注意", "対策が必要", ms -> ms + "ミリ秒");

		String html = new CriticalChainReportService().toHtml("テストプロジェクト", history, analysis, jaText);

		assertTrue(html.contains("<h2>観測履歴</h2>"));
		assertTrue(html.contains("<td>プロジェクトバッファ</td>"));
		assertTrue(!html.contains("<td>GREEN</td>"));
		assertTrue(html.contains("lang=\"ja\""), "HTML should have lang=ja: " + html);
		assertTrue(html.contains("CCPM レポート"), "HTML should contain Japanese title: " + html);
		assertTrue(html.contains("観測日時"), "HTML should contain Japanese history heading: " + html);
		assertTrue(html.contains("担当者"), "HTML should contain Japanese actor heading: " + html);
		assertTrue(html.contains("進捗率 %"), "HTML should contain Japanese progress heading: " + html);
		assertTrue(html.contains("消費率 %"), "HTML should contain Japanese consumption heading: " + html);
		assertTrue(html.contains("ゾーン"), "HTML should contain Japanese zone heading: " + html);
		assertTrue(html.contains("現在のバッファ"), "HTML should contain Japanese buffer heading: " + html);
		assertTrue(html.contains("計画"), "HTML should contain Japanese planned heading: " + html);
		assertTrue(html.contains("消費"), "HTML should contain Japanese consumed heading: " + html);
		assertTrue(html.contains("残り"), "HTML should contain Japanese remaining heading: " + html);
		assertTrue(html.contains("状態"), "HTML should contain Japanese status heading: " + html);
	}

	@Test
	void htmlWithAnalysisOutputsBufferTable() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		CriticalChainService.Analysis analysis = createMinimalAnalysis();
		CriticalChainReportService.ReportText enText = createEnglishReportText();

		String html = new CriticalChainReportService().toHtml("Test Project", history, analysis, enText);

		assertTrue(html.contains("<td>1000 ms</td><td>300 ms</td><td>700 ms</td>"));
		assertTrue(html.contains("Current Buffer"), "HTML should contain current buffer section: " + html);
		assertTrue(html.contains("Project buffer"), "HTML should contain project buffer row: " + html);
		assertTrue(html.contains("Planned"), "HTML should contain planned column: " + html);
		assertTrue(html.contains("Consumed"), "HTML should contain consumed column: " + html);
		assertTrue(html.contains("Remaining"), "HTML should contain remaining column: " + html);
		assertTrue(html.contains("Status"), "HTML should contain status column: " + html);
		assertTrue(html.contains("Safe"), "HTML should contain buffer status: " + html);
	}

	@Test
	void htmlWithoutAnalysisOutputsNoAnalysisText() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		CriticalChainReportService.ReportText enText = createEnglishReportText();

		String html = new CriticalChainReportService().toHtml("Test Project", history, null, enText);

		assertTrue(html.contains("No current analysis available."), "HTML should contain no-analysis text: " + html);
		assertTrue(!html.contains("Current Buffer"), "HTML should not contain current buffer section when analysis is null: " + html);
	}

	@Test
	void htmlEscapesHtmlSpecialCharacters() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		history.add(new CriticalChainBufferHistory.Point(Instant.now(), "actor1", "Actor <>&\" Name", 50.0, 30.0, "GREEN", "baseline1"));
		CriticalChainService.Analysis analysis = createMinimalAnalysis();
		CriticalChainReportService.ReportText enText = createEnglishReportText();

		String html = new CriticalChainReportService().toHtml("Test <>&\" Project", history, analysis, enText);

		assertTrue(html.contains("Test &lt;&gt;&amp;&quot; Project"), "Project name should be HTML-escaped: " + html);
		assertTrue(html.contains("Actor &lt;&gt;&amp;&quot; Name"), "Actor name should be HTML-escaped: " + html);
	}

	@Test
	void htmlRetractedObservationsNotIncluded() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		CriticalChainBufferHistory.Point point = new CriticalChainBufferHistory.Point(
			Instant.now(), "actor1", "Actor", 50.0, 30.0, "GREEN", "baseline1");
		history.add(point);
		// Retract the point
		history.retract(point.observationId(), "reason", "actor1", "Actor", Instant.now());

		CriticalChainReportService.ReportText enText = createEnglishReportText();
		String html = new CriticalChainReportService().toHtml("Test Project", history, null, enText);

		// Header "Actor" should still be present, but the data row with "Actor" should not
		assertTrue(html.contains("Actor"), "Header 'Actor' should be present: " + html);
		// The retracted observation's actor name should not appear in a data row
		assertTrue(!html.contains("<td>Actor</td>"), "Retracted observation should not appear in HTML data rows: " + html);
	}

	@Test
	void csvColumnOrderUnchanged() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		history.add(new CriticalChainBufferHistory.Point(Instant.now(), "actor1", "Actor", 50.0, 30.0, "GREEN", "baseline1"));
		String csv = new CriticalChainReportService().toCsv(history);
		String header = csv.lines().findFirst().orElse("");
		assertEquals("observedAt,actorId,actorName,progressPercent,consumptionPercent,zone,baselineId", header);
	}

	@Test
	void toBufferCsvColumnOrderUnchanged() {
		CriticalChainService.Analysis analysis = createMinimalAnalysis();
		String csv = new CriticalChainReportService().toBufferCsv(analysis);
		String header = csv.lines().findFirst().orElse("");
		assertEquals("kind,id,plannedMillis,consumedMillis,remainingMillis,status", header);
	}

	@Test
	void htmlForRightToLeftLanguagesDeclaresTheDirectionAndIsolatesMixedValues() {
		CriticalChainBufferHistory history = new CriticalChainBufferHistory();
		history.add(new CriticalChainBufferHistory.Point(Instant.parse("2026-01-02T03:04:05Z"), "actor1", "J. Smith (QA)", 50.0, 30.0, "GREEN", "baseline1"));
		var text = new CriticalChainReportService.ReportText(
			"ar", "تقرير", "السجل", "وقت", "المنفذ", "التقدم", "الاستهلاك", "المنطقة",
			"المخزن", "المخطط", "المستهلك", "المتبقي", "الحالة", "لا يوجد", "المشروع", "التغذية", "المورد",
			"آمن", "تنبيه", "إجراء", ms -> ms + " ms");

		String html = new CriticalChainReportService().toHtml("Plan (v2)", history, createMinimalAnalysis(), text);

		assertTrue(html.startsWith("<!DOCTYPE html><html lang=\"ar\" dir=\"rtl\"><head>"), html);
		assertTrue(html.contains("<h1>تقرير: <bdi>Plan (v2)</bdi></h1>"), html);
		assertTrue(html.contains("<td><bdi>1000 ms</bdi></td><td><bdi>300 ms</bdi></td><td><bdi>700 ms</bdi></td>"), html);
		assertTrue(html.contains("<td><bdi>2026-01-02T03:04:05Z</bdi></td><td><bdi>J. Smith (QA)</bdi></td>"), html);
	}

	@Test
	void htmlForLeftToRightLanguagesKeepsItsPreviousMarkup() {
		var service = new CriticalChainReportService();
		String html = service.toHtml("Plan", null, null, createEnglishReportText());

		assertTrue(html.startsWith("<!DOCTYPE html><html lang=\"en\"><head>"), html);
		assertTrue(html.contains("<h1>CCPM Report: Plan</h1>"), html);
		assertTrue(!html.contains("dir=") && !html.contains("<bdi>"), html);
	}

	private static CriticalChainService.Analysis createMinimalAnalysis() {
		CriticalChainService.Buffer buffer = new CriticalChainService.Buffer(
			1000L, 300L, 700L, 0.3, CriticalChainService.BufferStatus.GREEN, CriticalChainService.BufferKind.PROJECT);
		return new CriticalChainService.Analysis(
			null, List.of(), 1000L, java.util.Map.of(), buffer, java.util.Map.of(),
			java.util.Map.of(), List.of(), java.util.Map.of());
	}

	private static CriticalChainReportService.ReportText createEnglishReportText() {
		return new CriticalChainReportService.ReportText(
			"en", "CCPM Report", "History", "Observed", "Actor", "Progress %", "Buffer %", "Zone",
			"Current Buffer", "Planned", "Consumed", "Remaining", "Status", "No current analysis available.",
			"Project buffer", "Feeding buffer", "Resource buffer",
			"Safe", "Attention", "Action required", ms -> ms + " ms");
	}
}
