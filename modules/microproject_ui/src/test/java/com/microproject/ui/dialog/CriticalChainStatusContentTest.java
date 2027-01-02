/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.event.MouseEvent;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ArrayList;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ResourceBundle;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.text.Element;
import javax.swing.text.ElementIterator;
import javax.swing.text.StyleConstants;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainService.Analysis;
import com.microproject.schedule.ccpm.CriticalChainService.Buffer;
import com.microproject.schedule.ccpm.CriticalChainService.BufferStatus;
import com.microproject.ui.dialog.CriticalChainStatusDialogBox.Surface;
import com.microproject.ui.view.views.CriticalChainBufferChartPanel;
import com.microproject.ui.view.views.CriticalChainGraphPanel;
import com.microproject.ui.view.views.CriticalChainGraphScene;
import com.microproject.undo.DataFactoryUndoController;

class CriticalChainStatusContentTest {
	// These exports are HTML5, not XHTML. Read the local UTF-8 file without fetching anything.
	private record Report(HTMLDocument html) {
		static Report open(Path file) throws Exception {
			var kit = new HTMLEditorKit();
			var doc = (HTMLDocument) kit.createDefaultDocument();
			doc.putProperty("IgnoreCharsetDirective", Boolean.TRUE);
			try (var reader = Files.newBufferedReader(file)) { kit.read(reader, doc, 0); }
			return new Report(doc);
		}
		List<Element> elements(HTML.Tag tag) {
			var result = new ArrayList<Element>();
			var it = new ElementIterator(html);
			for (var e = it.first(); e != null; e = it.next())
				if (tag.equals(e.getAttributes().getAttribute(StyleConstants.NameAttribute))) result.add(e);
			return result;
		}
		String text(HTML.Tag tag, int index) throws javax.swing.text.BadLocationException {
			var e = elements(tag).get(index);
			return html.getText(e.getStartOffset(), e.getEndOffset()-e.getStartOffset()).strip();
		}
	}

	@Test
	void exportFreezesTheDisplayedBufferBeforeChoosingAFile(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
		var file = dir.resolve("report.html");
		var future = new java.util.concurrent.FutureTask<Void>(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("export", undo), undo);
			project.initialize(false, false);
			var pane = new CriticalChainStatusContent();
			var result = analysis(new Buffer(60_000L, 0L, 60_000L, 0D, BufferStatus.GREEN));
			pane.display(pane.begin(true), Surface.BUFFER_STATUS, result, new JPanel());
			CriticalChainStatusDialogBox.exportDisplayedReport(project, pane, true, () -> {
				pane.begin(true); // refresh while the chooser is open
				return file.toString();
			});
			var doc = Report.open(file);
			assertEquals(UsabilityStrings.text("ccpm.reportLanguage"), doc.elements(HTML.Tag.HTML).getFirst().getAttributes().getAttribute(HTML.Attribute.LANG));
			assertEquals(UsabilityStrings.text("ccpm.reportHistoryHeading"), doc.text(HTML.Tag.H2, 1));
			assertEquals(UsabilityStrings.text("ccpm.reportBufferKindProject"), doc.text(HTML.Tag.TD, 0));
			assertEquals(UsabilityStrings.ccpmDuration(60_000L), doc.text(HTML.Tag.TD, 1));
			CriticalChainStatusDialogBox.exportDisplayedReport(project, pane, true, () -> {
				pane.display(pane.begin(true), Surface.BUFFER_STATUS, result, new JPanel());
				return file.toString();
			});
			var loading = Report.open(file);
			assertEquals(0, loading.elements(HTML.Tag.TD).size());
			assertEquals(UsabilityStrings.text("ccpm.reportNoAnalysis"), loading.text(HTML.Tag.P, 0));
			return null;
		});
		SwingUtilities.invokeAndWait(future);
		future.get();
	}

	@Test
	void impactReportsMeasuredDelaysNotPercentageSharesAndHandlesMissingRows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("impact", undo), undo);
			project.initialize(false, false);
			var task = project.createScriptedTask();
			task.setName("Design");
			task.setStart(1_800_000_000_000L);
			long id = task.getUniqueId();
			var finish = new Buffer(3_600_000L, 7_200_000L, 0L, 1D, BufferStatus.RED);
			var merge = new Buffer(60_000L, 30_000L, 30_000L, .5D, BufferStatus.AMBER,
				CriticalChainService.BufferKind.FEEDING);
			var analysis = new Analysis(null, List.of(id), 0L, Map.of(), finish, Map.of(id, merge), Map.of(), List.of());
			for (boolean measured : List.of(false, true)) {
				var panel = new CriticalChainImpactPanel(analysis, Map.of(id, measured ? task.getStart() - 30_000L : 0L),
					List.of(task), target -> { assertSame(task, target); return false; });
				var layout = (BorderLayout)panel.getLayout();
				var label = (JLabel)layout.getLayoutComponent(BorderLayout.NORTH);
				assertTrue(label.getText().contains(UsabilityStrings.ccpmDuration(7_200_000L)));
				var combo = (javax.swing.JComboBox<?>)layout.getLayoutComponent(BorderLayout.CENTER);
				assertTrue(combo.getSelectedItem().toString().startsWith(measured
					? MessageFormat.format(UsabilityStrings.text("ccpm.impact.merge"), UsabilityStrings.ccpmDuration(30_000L))
					: UsabilityStrings.text("ccpm.impact.unknown")));
				((javax.swing.JButton)layout.getLayoutComponent(BorderLayout.LINE_END)).doClick(0);
				assertEquals(UsabilityStrings.text("ccpm.impact.hidden"), label.getText());
			}
		});
	}

	private static Analysis analysis(Buffer buffer) {
		// The recommendation deliberately differs from the applied buffer.
		return new Analysis(null, List.of(1L, 3L), 86_400_000L, Map.of(), buffer, Map.of(), Map.of(), List.of());
	}

	private static JComponent part(CriticalChainStatusContent pane, String position) {
		return (JComponent)((BorderLayout)pane.getLayout()).getLayoutComponent(position);
	}

	private static String line(JComponent heading, int index) {
		return ((JLabel)heading.getComponent(index)).getText();
	}

	@Test
	void previewKeepsRecommendationSeparateFromTheMeasuredPlanAndRemainingTime() {
		var result = analysis(new Buffer(1_800_000L, 1_798_750L, 1_250L, .9993, BufferStatus.RED));
		String recommendation = "24" + UsabilityStrings.text("ccpm.summary.hour");
		String planned = "30" + UsabilityStrings.text("ccpm.summary.minute");
		String remaining = MessageFormat.format(UsabilityStrings.text("ccpm.summary.seconds"), 1.25);
		assertEquals(MessageFormat.format(UsabilityStrings.text("ccpm.status"), 2, recommendation) + " "
			+ MessageFormat.format(UsabilityStrings.text("ccpm.bufferStatus"), remaining, planned,
				UsabilityStrings.text("ccpm.bufferChartRed")),
			ResourceLevelingDialogBox.ccpmPreviewText(result));
	}

	@Test
	void graphAndTooltipsKeepEachPlannedDurationAndStatus() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var project = new Buffer(28_800_000L, 7_200_000L, 21_600_000L, .25, BufferStatus.GREEN);
			var feeder = new Buffer(1_800_000L, 900_000L, 900_000L, .5, BufferStatus.AMBER,
				CriticalChainService.BufferKind.FEEDING);
			var resource = new Buffer(1_250L, 1_250L, 0, 1, BufferStatus.RED, CriticalChainService.BufferKind.RESOURCE);
			var result = new Analysis(null, List.of(1L), 86_400_000L, Map.of(), project, Map.of(1L, feeder),
				Map.of(), List.of(), Map.of(2L, resource));
			var scene = CriticalChainGraphScene.from(null, result);
			var graph = new CriticalChainGraphPanel(null);
			graph.setAnalysis(result);
			assertDetail(graph, scene.node("project-buffer"), "8" + UsabilityStrings.text("ccpm.summary.hour") + " "
				+ UsabilityStrings.text("ccpm.bufferChartGreen"));
			assertDetail(graph, scene.node("feeding-buffer:1"), "30" + UsabilityStrings.text("ccpm.summary.minute") + " "
				+ UsabilityStrings.text("ccpm.bufferChartAmber"));
			assertDetail(graph, scene.node("resource-buffer:2"),
				MessageFormat.format(UsabilityStrings.text("ccpm.summary.seconds"), 1.25) + " "
				+ UsabilityStrings.text("ccpm.bufferChartRed"));
		});
	}

	private static void assertDetail(CriticalChainGraphPanel graph, CriticalChainGraphScene.Node node, String expected) {
		assertEquals(expected, node.detail());
		var hover = new MouseEvent(graph, MouseEvent.MOUSE_MOVED, 0, 0,
			node.bounds().x() + 5, node.bounds().y() + 5, 0, false);
		assertEquals(node.title() + " (" + expected + ")", graph.getToolTipText(hover));
	}

	@Test
	@ResourceLock(Resources.LOCALE)
	void arabicGraphTooltipAndExportedReportUseOneDigitStyle(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
			throws Exception {
		var file = dir.resolve("report-ar.html");
		Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag("ar-SA"));
			var future = new java.util.concurrent.FutureTask<Void>(() -> {
				var result = analysis(new Buffer(3_723_250L, 0L, 3_723_250L, 0D, BufferStatus.GREEN));
				var graph = new CriticalChainGraphPanel(null);
				graph.setAnalysis(result);
				var node = CriticalChainGraphScene.from(null, result).node("project-buffer");
				assertTrue(node.detail().startsWith("١س ٢د ٣٫٢٥ ث "), node.detail());
				assertDetail(graph, node, node.detail());
				var undo = new DataFactoryUndoController();
				var project = Project.createProject(ResourcePool.createRourcePool("export-ar", undo), undo);
				project.initialize(false, false);
				var pane = new CriticalChainStatusContent();
				pane.display(pane.begin(true), Surface.BUFFER_STATUS, result, new JPanel());
				CriticalChainStatusDialogBox.exportDisplayedReport(project, pane, true, () -> file.toString());
				var doc = Report.open(file);
				assertEquals("١س ٢د ٣٫٢٥ ث", doc.text(HTML.Tag.TD, 1));
				assertEquals("٠ ث", doc.text(HTML.Tag.TD, 2));
				return null;
			});
			SwingUtilities.invokeAndWait(future);
			future.get();
		} finally {
			Locale.setDefault(previous);
		}
	}

	@ParameterizedTest
	@CsvSource({ "en,Safe,Attention,Action required", "ja,安全,注意,対策が必要" })
	@ResourceLock(Resources.LOCALE)
	void previewAndNetworkShowTheBufferStatusInTheUiLanguage(String language, String green, String amber, String red)
			throws Exception {
		var previous = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag(language));
			SwingUtilities.invokeAndWait(() -> {
				var words = Map.of(BufferStatus.GREEN, green, BufferStatus.AMBER, amber, BufferStatus.RED, red);
				for (BufferStatus status : BufferStatus.values()) {
					var result = analysis(new Buffer(60_000L, 30_000L, 30_000L, .5, status));
					var graph = new CriticalChainGraphPanel(null);
					graph.setAnalysis(result);
					var node = CriticalChainGraphScene.from(null, result).node("project-buffer");
					var hover = new MouseEvent(graph, MouseEvent.MOUSE_MOVED, 0, 0,
						node.bounds().x() + 5, node.bounds().y() + 5, 0, false);
					for (String shown : List.of(ResourceLevelingDialogBox.ccpmPreviewText(result), node.detail(),
							graph.getToolTipText(hover))) {
						assertTrue(shown.contains(words.get(status)), shown);
						for (BufferStatus raw : BufferStatus.values()) assertFalse(shown.contains(raw.name()), shown);
					}
				}
			});
		} finally {
			Locale.setDefault(previous);
		}
	}

	@Test
	void newerRefreshAndCloseInvalidateBothOldSuccessAndFailure() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var pane = new CriticalChainStatusContent();
			long old = pane.begin(true);
			assertEquals(UsabilityStrings.text("ccpm.loading"), line(pane, 0));
			long current = pane.begin(true);
			assertFalse(pane.current(old));
			var view = new JPanel();
			var result = analysis(new Buffer(90_000L, 30_000L, 60_000L, 1.0 / 3, BufferStatus.GREEN));
			pane.display(current, Surface.NETWORK, result, view);
			pane.message(old, "ccpm.analysisFailed");
			pane.display(old, Surface.BUFFER_STATUS, result, new JPanel());
			assertSame(result, pane.displayedAnalysis());
			assertSame(view, part(pane, BorderLayout.CENTER));
			for (String key : List.of("ccpm.analysisStale", "ccpm.analysisFailed", "ccpm.duplicateTaskId")) {
				long next = pane.begin(true);
				assertNull(part(pane, BorderLayout.NORTH));
				assertNull(pane.displayedAnalysis());
				pane.message(next, key);
				assertNull(pane.displayedAnalysis());
				assertEquals(1, pane.getComponentCount());
				assertEquals(UsabilityStrings.text(key), line(pane, 0));
			}
			long last = pane.begin(true);
			pane.cancelPending();
			pane.display(last, Surface.NETWORK, result, view);
			assertNull(part(pane, BorderLayout.NORTH));
			pane.begin(false);
			assertNull(pane.displayedAnalysis());
			pane.message(last, "ccpm.analysisFailed");
			assertEquals(UsabilityStrings.text("ccpm.noAppliedPlan"), line(pane, 0));
		});
	}

	@Test
	void sameMeasuredValuesHaveDistinctAccessibleGuidanceOnEachSurface() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var pane = new CriticalChainStatusContent();
			var result = analysis(new Buffer(3_660_000L, 3_658_750L, 1_250L, .99966, BufferStatus.RED));
			for (Surface surface : Surface.values()) {
				var view = new JPanel();
				pane.display(pane.begin(true), surface, result, view);
				var heading = part(pane, BorderLayout.NORTH);
				boolean network = surface == Surface.NETWORK;
				String title = UsabilityStrings.text(network ? "ccpm.summary.network" : "ccpm.summary.monitor");
				String hint = UsabilityStrings.text(network ? "ccpm.summary.explore" : "ccpm.summary.history");
				assertEquals(MessageFormat.format(title, 2), line(heading, 0));
				assertEquals(MessageFormat.format(UsabilityStrings.text("ccpm.summary.buffer"),
					MessageFormat.format(UsabilityStrings.text("ccpm.summary.seconds"), 1.25),
					"1" + UsabilityStrings.text("ccpm.summary.hour") + " 1" + UsabilityStrings.text("ccpm.summary.minute")),
					line(heading, 1));
				assertEquals(hint, line(heading, 2));
				assertEquals(UsabilityStrings.text("ccpm.summary.title"), heading.getAccessibleContext().getAccessibleName());
				String help = UsabilityStrings.text(network ? "ccpm.summary.exploreHelp" : "ccpm.summary.historyHelp");
				assertEquals(help, heading.getAccessibleContext().getAccessibleDescription());
				assertEquals(help, ((JLabel)heading.getComponent(2)).getToolTipText());
				assertTrue(heading.getMinimumSize().width <= 40, "labels must not force a wide dock");
				assertSame(result, pane.displayedAnalysis());
			assertSame(view, part(pane, BorderLayout.CENTER));
			}
		});
	}

	@Test
	void zeroIsNotAMissingMeasurementOrDifferentPolicy() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var pane = new CriticalChainStatusContent();
			for (Surface surface : List.of(Surface.NETWORK, Surface.BUFFER_STATUS)) {
				pane.display(pane.begin(true), surface, analysis(new Buffer(60_000, 180_000, 0, 1, BufferStatus.RED)), new JPanel());
				assertEquals(MessageFormat.format(UsabilityStrings.text("ccpm.summary.overrun"),
					UsabilityStrings.ccpmDuration(120_000), UsabilityStrings.ccpmDuration(60_000)),
					line(part(pane, BorderLayout.NORTH), 1));
			}
			var exhausted = analysis(new Buffer(1, 1, 0, 1, BufferStatus.RED));
			pane.display(pane.begin(true), Surface.BUFFER_STATUS, exhausted, new JPanel());
			var heading = part(pane, BorderLayout.NORTH);
			String seconds = UsabilityStrings.text("ccpm.summary.seconds");
			assertEquals(MessageFormat.format(UsabilityStrings.text("ccpm.summary.exhausted"),
				MessageFormat.format(seconds, 0.001)), line(heading, 1));
			pane.display(pane.begin(true), Surface.BUFFER_STATUS,
				analysis(new Buffer(0, 0, 0, 0, BufferStatus.GREEN)), new JPanel());
			assertEquals(UsabilityStrings.text("ccpm.summary.none"), line(part(pane, BorderLayout.NORTH), 1));
			pane.display(pane.begin(true), Surface.BUFFER_STATUS, null, new JPanel());
			heading = part(pane, BorderLayout.NORTH);
			assertEquals(UsabilityStrings.text("ccpm.summary.recorded"), line(heading, 0));
			assertEquals(UsabilityStrings.text("ccpm.summary.reopen"), line(heading, 1));
			assertEquals(2, heading.getComponentCount());
		});
	}

	@Test
	void existingChartOwnsObservationAndSelectionNotTheHeading() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("ccpm-summary", undo), undo);
			project.setReadOnly(true);
			var result = analysis(new Buffer(60_000L, 0, 60_000L, 0, BufferStatus.GREEN));
			var chart = new CriticalChainBufferChartPanel(project);
			chart.setAnalysis(result, true);
			assertEquals(1, chart.activeObservationCount());
			var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
			var points = List.copyOf(history.points());
			var dirty = project.captureDirtyState();
			var revision = project.getMutationState().revision();
			var pane = new CriticalChainStatusContent();
			pane.display(pane.begin(true), Surface.BUFFER_STATUS, result, chart);
			chart.setSize(600, 320);
			chart.selectAt(64, 320 - 52); // first observation, zero progress and consumption
			assertNotNull(chart.selectedPoint());
			pane.display(pane.begin(true), Surface.BUFFER_STATUS, result, chart);
			assertEquals(points.getFirst(), chart.selectedPoint());
			assertEquals(points, history.points());
			assertSame(history, project.findTransientDocumentState(CriticalChainBufferHistory.class));
			assertEquals(dirty, project.captureDirtyState());
			assertEquals(revision, project.getMutationState().revision());
			assertNull(project.findTransientDocumentState(CriticalChainService.Settings.class));
			assertFalse(undo.canUndo());
			assertTrue(project.isReadOnly());
		});
	}

	@Test
	void eachDocumentOwnsItsRefreshEvenWhenTheRequestNumbersMatch() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var first = new CriticalChainStatusContent();
			var second = new CriticalChainStatusContent();
			long firstRequest = first.begin(true);
			second.begin(false);
			var graph = new JPanel();
			first.display(firstRequest, Surface.NETWORK,
				analysis(new Buffer(0, 0, 0, 0, BufferStatus.GREEN)), graph);
			assertSame(graph, part(first, BorderLayout.CENTER));
			assertEquals(UsabilityStrings.text("ccpm.noAppliedPlan"), line(second, 0));
			assertNull(part(second, BorderLayout.NORTH));
			second.cancelPending();
			assertTrue(first.current(firstRequest));
		});
	}

	@Test
	void changedBufferPolicyCannotPresentARecommendationAsApplied() {
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		settings.setBufferFraction(.5);
		var baseline = new CriticalChainService.Baseline(1L, 0L, .5, List.of(1L), Map.of(), Map.of());
		assertTrue(CriticalChainStatusDialogBox.isMeasured(baseline, settings));
		assertFalse(CriticalChainStatusDialogBox.isMeasured(null, settings));
		assertFalse(CriticalChainStatusDialogBox.isMeasured(
			new CriticalChainService.Baseline(0L, 0L, .5, List.of(), Map.of(), Map.of()), settings));
		settings.setBufferFraction(.25);
		assertFalse(CriticalChainStatusDialogBox.isMeasured(baseline, settings));
	}

	@Test
	void undoAndRedoOfAnObservationRetractionAlwaysReloadTheHistoryDisplay() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("ccpm-replay", undo), undo);
			var chart = new CriticalChainBufferChartPanel(project);
			chart.setAnalysis(analysis(new Buffer(60_000L, 30_000L, 30_000L, .5, BufferStatus.AMBER)), true);
			var point = project.findTransientDocumentState(CriticalChainBufferHistory.class).points().getFirst();
			assertTrue(new com.microproject.schedule.ccpm.CriticalChainBufferHistoryService()
				.retract(project, point.observationId(), "duplicate", "test", "test").changed());
			chart.reloadHistory();
			assertEquals(0, chart.activeObservationCount());

			CriticalChainStatusDialogBox.replayHistory(project, true, chart);
			assertEquals(1, chart.activeObservationCount(), "undo must refresh the chart even without a revision change");
			CriticalChainStatusDialogBox.replayHistory(project, false, chart);
			assertEquals(0, chart.activeObservationCount(), "redo must refresh the chart even without a revision change");
		});
	}

	@Test
	void networkSurfaceKeepsTheGraphWhileOnlyTheBufferScreenFallsBackToHistory() {
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		settings.setBufferFraction(.25);
		var baseline = new CriticalChainService.Baseline(1L, 0L, .5, List.of(1L), Map.of(), Map.of());
		var withBuffer = analysis(new Buffer(60_000L, 30_000L, 30_000L, .5, BufferStatus.AMBER));
		var withoutBuffer = analysis(null);
		for (var changed : List.of(baseline, new CriticalChainService.Baseline(0L, 0L, .5, List.of(), Map.of(), Map.of()))) {
			assertFalse(CriticalChainStatusDialogBox.showsHistoryOnly(Surface.NETWORK, withBuffer, changed, settings));
			assertTrue(CriticalChainStatusDialogBox.showsHistoryOnly(Surface.BUFFER_STATUS, withBuffer, changed, settings));
		}
		assertFalse(CriticalChainStatusDialogBox.showsHistoryOnly(Surface.NETWORK, withoutBuffer, baseline, settings));
		assertTrue(CriticalChainStatusDialogBox.showsHistoryOnly(Surface.BUFFER_STATUS, withoutBuffer, baseline, settings));
		settings.setBufferFraction(.5);
		assertFalse(CriticalChainStatusDialogBox.showsHistoryOnly(Surface.BUFFER_STATUS, withBuffer, baseline, settings));
	}

	@Test
	void recordedOnlyDoesNotFabricateAZeroPointAndSupportsRetractionUndo() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("ccpm-history", undo), undo);
			var chart = new CriticalChainBufferChartPanel(project);
			chart.showRecordedHistory();
			assertNull(project.findTransientDocumentState(CriticalChainBufferHistory.class));
			chart.setAnalysis(analysis(new Buffer(60_000L, 30_000L, 30_000L, .5, BufferStatus.AMBER)), true);
			var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
			var points = history.points();
			assertEquals(1, points.size());
			assertEquals(50D, points.getFirst().consumptionPercent());
			chart.showRecordedHistory();
			assertEquals(points, history.points());
			assertEquals(1, chart.activeObservationCount());
			var commands = new com.microproject.schedule.ccpm.CriticalChainBufferHistoryService();
			assertTrue(commands.retract(project, points.getFirst().observationId(), "duplicate", "test", "test").changed());
			chart.reloadHistory();
			assertEquals(0, chart.activeObservationCount());
			undo.undo();
			chart.showRecordedHistory();
			assertEquals(points, history.points());
			assertEquals(1, chart.activeObservationCount());
			undo.redo();
			chart.showRecordedHistory();
			assertTrue(history.points().isEmpty());
			assertEquals(1, history.retractions().size());
		});
	}

	@Test
	void bothLanguagesHaveDedicatedStatusAndGuidance() {
		String name = "com.microproject.ui.dialog.usability";
		var en = ResourceBundle.getBundle(name, Locale.ROOT);
		var ja = ResourceBundle.getBundle(name, Locale.JAPANESE);
		for (String suffix : List.of("network", "monitor", "title", "buffer", "unavailable",
				"explore", "history", "hour", "minute", "seconds", "none", "exhausted", "overrun", "recorded", "reopen",
				"exploreHelp", "historyHelp")) {
			String key = "ccpm.summary." + suffix;
			assertFalse(en.getString(key).isBlank());
			assertFalse(ja.getString(key).isBlank());
			assertNotEquals(en.getString(key), ja.getString(key));
		}
	}
}
