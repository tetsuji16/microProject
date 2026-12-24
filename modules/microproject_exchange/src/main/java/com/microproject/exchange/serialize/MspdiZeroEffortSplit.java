/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange.serialize;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import static com.microproject.exchange.serialize.MSPDISerializer.appendTextElement;
import static com.microproject.exchange.serialize.MSPDISerializer.childElement;
import static com.microproject.exchange.serialize.MSPDISerializer.childText;
import static com.microproject.exchange.serialize.MSPDISerializer.formatMspdiWallTime;
import java.util.List;
import java.util.Map;
import org.mpxj.ResourceAssignment;
import org.mpxj.TimephasedWork;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.exchange.normalize.ExternalDuration;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;

/** A standard, unassigned MSPDI placeholder encodes the shape in duration buckets without booking labor. */
final class MspdiZeroEffortSplit {
	private MspdiZeroEffortSplit() { }

	static void write(Document document, NodeList nodes, Map<ResourceAssignment, Assignment> exported) throws IOException {
		var pending = new HashMap<String, NormalTask>();
		for (var entry : exported.entrySet()) {
			var row = entry.getValue();
			if (!(row.getTask() instanceof NormalTask task) || !task.isNormal() || task.isWbsParent()
					|| task.isSubproject() || task.isExternal() || task.hasRealAssignments() || !row.isDefault()
					|| task.getAssignments().size() != 1 || task.getImportedTaskSplitIntervals().isEmpty()
					|| task.getWork(null) != 0 || task.getActualWork(null) != 0 || task.getRemainingWork() != 0
					|| row.getWork(null) != 0 || row.getActualWork(null) != 0 || row.getRemainingWork() != 0
					|| row.getWorkContour().isPersonal() || row.hasImportedTimephasedWork()) continue;
			if (entry.getKey().getUniqueID() == null || pending.put(entry.getKey().getUniqueID().toString(), task) != null)
				throw new IOException("Missing or duplicate zero-effort split identity");
		}
		for (int i = 0; i < nodes.getLength(); i++) {
			var node = (Element) nodes.item(i);
			var task = pending.remove(childText(node, "UID"));
			if (task == null) continue;
			if (!"-65535".equals(childText(node, "ResourceUID")) || !Long.toString(task.getUniqueId()).equals(childText(node, "TaskUID")))
				throw new IOException("Wrong MSPDI owner for zero-effort split");
			var cal = task.getEffectiveWorkCalendar();
			List<TimephasedWork> periods = new ArrayList<>();
			task.consumeIntervals(span -> {
				long start = cal.adjustInsideCalendar(span.getStart(), false);
				long finish = cal.adjustInsideCalendar(span.getEnd(), true);
				long duration = cal.compare(finish, start, false);
				if (duration > 0) {
					int first = periods.size();
					MPXConverter.appendDailyTimephasedWork(periods, start, finish, duration, cal);
					// Preserve a restart anchored at the preceding nonworking evening/weekend.
					// Work is unchanged; moving it to next opening changes the stored gap.
					periods.get(first).setStart(MpxDates.fromModelWallTime(span.getStart()));
				}
			});
			long total = 0;
			for (var period : periods) {
				long start = MpxDates.toModelWallTime(period.getStart());
				long end = MpxDates.toModelWallTime(period.getFinish());
				total = Math.addExact(total, cal.compare(end, start, false));
			}
			if (periods.size() < 2 || total != task.getDurationMillis()
					|| MpxDates.toModelWallTime(periods.getFirst().getStart()) != task.getStart()
					|| MpxDates.toModelWallTime(periods.getLast().getFinish()) != task.getEnd())
				throw new IOException("Cannot faithfully write zero-effort split calendar");
			var existing = node.getElementsByTagNameNS(node.getNamespaceURI(), "TimephasedData");
			for (int j = 0; j < existing.getLength(); j++) {
				var row = (Element) existing.item(j);
				if (row.getParentNode() == node && ("1".equals(childText(row, "Type")) || "2".equals(childText(row, "Type"))))
					throw new IOException("Ambiguous work rows for zero-effort split");
			}
			required(node, "Start").setTextContent(formatMspdiWallTime(task.getStart()));
			required(node, "Finish").setTextContent(formatMspdiWallTime(task.getEnd()));
			// The flat placeholder ends before the task does, because it does not contain the gaps.
			replaceIfPresent(node, "ActualFinish", task.getActualFinish());
			replaceIfPresent(node, "Stop", task.getStop());
			replaceIfPresent(node, "Resume", task.getResume());
			Element contour = required(node, "WorkContour");
			contour.setTextContent("8");
			// Keep schema order even if the upstream writer elided the zero scalars.
			zeroBefore(node, "ActualWork", "ACWP", "Confirmed", "Cost", "CostRateTable", "CostVariance", "CV", "Delay", "Finish");
			zeroBefore(node, "RemainingWork", "ResponsePending", "Start");
			zeroBefore(node, "Work", "WorkContour");
			long stop = task.getStop();
			for (var span : splitAt(periods, stop)) {
				long spanStart = MpxDates.toModelWallTime(span.getStart());
				long spanFinish = MpxDates.toModelWallTime(span.getFinish());
				var r = document.createElementNS(node.getNamespaceURI(), "TimephasedData");
				node.appendChild(r);
				// The completed prefix is the actual shape; everything after the stop is still planned.
				appendTextElement(document, r, "Type", spanFinish <= stop ? "2" : "1");
				appendTextElement(document, r, "UID",childText(node, "UID"));
				appendTextElement(document, r, "Start",formatMspdiWallTime(spanStart));
				appendTextElement(document, r, "Finish",formatMspdiWallTime(spanFinish));
				appendTextElement(document, r, "Unit", "2");
				appendTextElement(document, r, "Value",ExternalDuration.formatMspdiMillis(cal.compare(spanFinish, spanStart, false)));
			}
		}
		if (!pending.isEmpty()) throw new IOException("Missing zero-effort split assignment");
	}

	/** Divides the period that contains the stop, so each written row is wholly actual or wholly planned. */
	private static List<TimephasedWork> splitAt(List<TimephasedWork> periods, long stop) {
		List<TimephasedWork> rows = new ArrayList<>(periods.size() + 1);
		for (var period : periods) {
			if (MpxDates.toModelWallTime(period.getStart()) < stop && stop < MpxDates.toModelWallTime(period.getFinish())) {
				var done = new TimephasedWork();
				done.setStart(period.getStart());
				done.setFinish(MpxDates.fromModelWallTime(stop));
				rows.add(done);
				period.setStart(MpxDates.fromModelWallTime(stop));
			}
			rows.add(period);
		}
		return rows;
	}

	private static void replaceIfPresent(Element parent, String name, long date) {
		Element value = childElement(parent, name);
		if (value != null && date > 0L) value.setTextContent(formatMspdiWallTime(date));
	}

	private static Element required(Element parent, String name) throws IOException {
		Element value = childElement(parent, name);
		if (value == null) throw new IOException("Missing " + name + " for zero-effort split");
		return value;
	}

	private static void zeroBefore(Element parent, String name, String... successors) throws IOException {
		Element value = childElement(parent, name);
		if (value != null) {
			value.setTextContent("PT0H0M0S");
			return;
		}
		for (String next : successors) {
			Element anchor = childElement(parent, next);
			if (anchor != null) {
				value = parent.getOwnerDocument().createElementNS(parent.getNamespaceURI(), name);
				value.setTextContent("PT0H0M0S");
				parent.insertBefore(value, anchor);
				return;
			}
		}
		throw new IOException("Cannot place " + name + " for zero-effort split");
	}
}
