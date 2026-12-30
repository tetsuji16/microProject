/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import com.microproject.util.MarkupEscape;
import java.time.ZoneOffset;
import java.time.temporal.IsoFields;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Deterministic CSV/HTML reports built from persisted CCPM observations. */
public final class CriticalChainReportService {
	private static final Set<String> RIGHT_TO_LEFT_LANGUAGES = Set.of("ar", "fa", "ur", "he", "iw");

	/** Localized text bundle for CCPM reports. */
	public record ReportText(String languageCode,
		String title,
		String historyTitle, String historyObserved,
		String historyActor,
		String historyProgressPercent,
		String historyConsumptionPercent,
		String historyZone,
		String currentBufferKind,
		String currentBufferPlanned,
		String currentBufferConsumed,
		String currentBufferRemaining,
		String currentBufferStatus,
		String noAnalysis,
		String bufferKindProject,
		String bufferKindFeeding,
		String bufferKindResource,
		String bufferStatusGreen,
		String bufferStatusAmber,
		String bufferStatusRed, java.util.function.LongFunction<String> duration) {
	}

	/** Exports the same typed buffer projection used by supported CCPM views. */
	public String toBufferCsv(CriticalChainService.Analysis analysis) {
		StringBuilder out = new StringBuilder("kind,id,plannedMillis,consumedMillis,remainingMillis,status\n");
		if (analysis == null) return out.toString();
		appendBuffer(out, "PROJECT", "project", analysis.projectBuffer());
		for (var entry : analysis.feedingBuffers().entrySet()) appendBuffer(out, "FEEDING", entry.getKey().toString(), entry.getValue());
		for (var entry : analysis.resourceBuffers().entrySet()) appendBuffer(out, "RESOURCE", entry.getKey().toString(), entry.getValue());
		return out.toString();
	}

	private static void appendBuffer(StringBuilder out, String kind, String id, CriticalChainService.Buffer buffer) {
		if (buffer != null) out.append(kind).append(',').append(id).append(',').append(buffer.plannedMillis()).append(',')
			.append(buffer.consumedMillis()).append(',').append(buffer.remainingMillis()).append(',').append(buffer.status()).append('\n');
	}

	public String toCsv(CriticalChainBufferHistory history) {
		StringBuilder out = new StringBuilder("observedAt,actorId,actorName,progressPercent,consumptionPercent,zone,baselineId\n");
		if (history != null) for (CriticalChainBufferHistory.Point p : history.points()) {
			out.append(csv(p.observedAt().toString())).append(',').append(csv(p.actorId())).append(',').append(csv(p.actorName())).append(',')
				.append(p.progressPercent()).append(',').append(p.consumptionPercent()).append(',').append(csv(p.zone())).append(',').append(csv(p.baselineId())).append('\n');
		}
		return out.toString();
	}

	/**
	 * Generates an HTML report for CCPM.
	 *
	 * @param projectName the project name (may be {@code null})
	 * @param history the buffer history (may be {@code null})
	 * @param analysis the current CCPM analysis (may be {@code null})
	 * @param text localized text bundle (must not be {@code null})
	 * @return HTML report as a string
	 */
	public String toHtml(String projectName, CriticalChainBufferHistory history,
			CriticalChainService.Analysis analysis, ReportText text) {
		StringBuilder out = new StringBuilder("<!DOCTYPE html><html lang=\"");
		boolean rtl = isRightToLeft(text.languageCode());
		// Left-to-right reports carry no direction attributes and keep their previous bytes.
		out.append(MarkupEscape.escape(text.languageCode())).append(rtl ? "\" dir=\"rtl" : "").append("\"><head><meta charset=\"utf-8\"/><title>");
		out.append(MarkupEscape.escapeHtml(text.title())).append("</title></head><body><h1>");
		out.append(MarkupEscape.escapeHtml(text.title())).append(": ");
		out.append(isolated(MarkupEscape.escapeHtml(projectName == null ? "" : projectName), rtl)).append("</h1>");

		// Current buffer table if analysis is provided
		if (analysis != null) {
			out.append("<h2>").append(MarkupEscape.escapeHtml(text.currentBufferKind())).append("</h2>");
			out.append("<table><thead><tr><th>").append(MarkupEscape.escapeHtml(text.currentBufferKind())).append("</th>")
				.append("<th>").append(MarkupEscape.escapeHtml(text.currentBufferPlanned())).append("</th>")
				.append("<th>").append(MarkupEscape.escapeHtml(text.currentBufferConsumed())).append("</th>")
				.append("<th>").append(MarkupEscape.escapeHtml(text.currentBufferRemaining())).append("</th>")
				.append("<th>").append(MarkupEscape.escapeHtml(text.currentBufferStatus())).append("</th></tr></thead><tbody>");

			appendBufferHtml(out, text.bufferKindProject(), null, analysis.projectBuffer(), text, rtl);
			for (var entry : analysis.feedingBuffers().entrySet())
				appendBufferHtml(out, text.bufferKindFeeding(), entry.getKey().toString(), entry.getValue(), text, rtl);
			for (var entry : analysis.resourceBuffers().entrySet())
				appendBufferHtml(out, text.bufferKindResource(), entry.getKey().toString(), entry.getValue(), text, rtl);

			out.append("</tbody></table>");
		} else {
			out.append("<p>").append(MarkupEscape.escapeHtml(text.noAnalysis())).append("</p>");
		}

		// History table
		out.append("<h2>").append(MarkupEscape.escapeHtml(text.historyTitle())).append("</h2>");
		out.append("<table><thead><tr><th>").append(MarkupEscape.escapeHtml(text.historyObserved())).append("</th>")
			.append("<th>").append(MarkupEscape.escapeHtml(text.historyActor())).append("</th>")
			.append("<th>").append(MarkupEscape.escapeHtml(text.historyProgressPercent())).append("</th>")
			.append("<th>").append(MarkupEscape.escapeHtml(text.historyConsumptionPercent())).append("</th>")
			.append("<th>").append(MarkupEscape.escapeHtml(text.historyZone())).append("</th></tr></thead><tbody>");

		if (history != null) {
			for (CriticalChainBufferHistory.Point p : history.points()) {
				out.append("<tr><td>").append(isolated(MarkupEscape.escapeHtml(p.observedAt().toString()), rtl)).append("</td><td>")
					.append(isolated(MarkupEscape.escapeHtml(p.actorName()), rtl)).append("</td><td>")
					.append(p.progressPercent()).append("</td><td>")
					.append(p.consumptionPercent()).append("</td><td>")
					.append(MarkupEscape.escapeHtml(switch (p.zone()) { case "GREEN" -> text.bufferStatusGreen(); case "AMBER" -> text.bufferStatusAmber(); case "RED" -> text.bufferStatusRed(); default -> p.zone(); })).append("</td></tr>");
			}
		}
		return out.append("</tbody></table></body></html>").toString();
	}

	private void appendBufferHtml(StringBuilder out, String kindName, String id,
			CriticalChainService.Buffer buffer, ReportText text, boolean rtl) {
		if (buffer == null) return;
		String statusText = switch (buffer.status()) {
			case GREEN -> text.bufferStatusGreen();
			case AMBER -> text.bufferStatusAmber();
			case RED -> text.bufferStatusRed();
		};
		out.append("<tr><td>").append(MarkupEscape.escapeHtml(kindName))
			.append(id == null ? "" : " " + isolated(MarkupEscape.escapeHtml(id), rtl)).append("</td>")
			.append("<td>").append(isolated(MarkupEscape.escapeHtml(text.duration().apply(buffer.plannedMillis())), rtl)).append("</td>")
			.append("<td>").append(isolated(MarkupEscape.escapeHtml(text.duration().apply(buffer.consumedMillis())), rtl)).append("</td>")
			.append("<td>").append(isolated(MarkupEscape.escapeHtml(text.duration().apply(buffer.remainingMillis())), rtl)).append("</td>")
			.append("<td>").append(MarkupEscape.escapeHtml(statusText)).append("</td></tr>");
	}

	/** Right-to-left languages the product offers; a UI test keeps this equal to the Swing rule. */
	public static boolean isRightToLeft(String languageCode) {
		return RIGHT_TO_LEFT_LANGUAGES.contains(Locale.forLanguageTag(languageCode).getLanguage());
	}

	// Keeps Latin names, identifiers and signed values in their own direction inside right-to-left text.
	private static String isolated(String escaped, boolean rtl) {
		return rtl ? "<bdi>" + escaped + "</bdi>" : escaped;
	}

	public void writeCsv(Path target, CriticalChainBufferHistory history) throws IOException {
		Files.writeString(target, toCsv(history));
	}

	public void writeHtml(Path target, String projectName, CriticalChainBufferHistory history,
			CriticalChainService.Analysis analysis, ReportText text) throws IOException {
		Files.writeString(target, toHtml(projectName, history, analysis, text));
	}

	public List<CriticalChainBufferHistory.Point> isoWeek(CriticalChainBufferHistory history, int week) {
		if (history == null) return List.of();
		return history.points().stream().filter(p -> p.observedAt().atZone(ZoneOffset.UTC).get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) == week).toList();
	}

	/**
	 * CSV-escapes a value: wraps in double quotes if it contains comma, double quote, CR, or LF.
	 * Doubles any embedded double quotes.
	 */
	private static String csv(String value) {
		String s = value == null ? "" : value;
		boolean needsQuotes = s.contains(",") || s.contains("\"") || s.contains("\r") || s.contains("\n");
		if (!needsQuotes) return s;
		return "\"" + s.replace("\"", "\"\"") + "\"";
	}
}
