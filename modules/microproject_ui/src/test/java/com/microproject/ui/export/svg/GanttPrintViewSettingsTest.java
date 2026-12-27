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
package com.microproject.ui.export.svg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.print.PrinterException;
import java.lang.reflect.RecordComponent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import javax.print.PrintService;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.ProgressLineSettings;
import com.microproject.model.task.Project;
import com.microproject.model.task.TaskPathAnalyzer;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.preference.GlobalPreferences;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.print.GraphPageable;
import com.microproject.ui.print.ViewPrintable;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.gantt.GanttBarColorScheme;
import com.microproject.ui.view.gantt.GanttViewSettings;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;
import com.microproject.view.configuration.GanttBarFormatOverrides;

/** Issue #3227: the printed, PDF and image copy of the Gantt chart is formatted like the chart on screen. */
@ResourceLock("LookAndFeel")
class GanttPrintViewSettingsTest {
	private static final long DAY = 24L * 60L * 60L * 1000L;
	private static final Color MARK = new Color(0x00C853);

	/** @param names the {@link GanttViewSettings} components this case changes. */
	private record Case(String names, Consumer<Fixture> prepare, Consumer<Fixture> change) {
		@Override public String toString() {
			return names;
		}
	}

	private static Case of(String names, Consumer<Fixture> change) {
		return new Case(names, f -> { }, change);
	}

	private static Case of(String names, Consumer<Fixture> prepare, Consumer<Fixture> change) {
		return new Case(names, prepare, change);
	}

	static Stream<Case> cases() {
		Consumer<Fixture> major = f -> f.gantt.setTimescaleMajorLineVisible(true);
		Consumer<Fixture> minor = f -> f.gantt.setTimescaleMinorLineVisible(true);
		Consumer<Fixture> boundary = f -> f.gantt.setNonWorkingBoundaryVisible(true);
		Consumer<Fixture> named = f -> f.gantt.setAnnotationFieldId("Field.name");
		return Stream.of(
				of("gridLinesVisible", f -> f.gantt.setGridLinesVisible(false)),
				of("gridLineColor", f -> f.gantt.setGridLineColor(MARK)),
				of("projectStartLineVisible", f -> f.gantt.setProjectStartLineVisible(false)),
				of("projectLineStyle", f -> f.gantt.setProjectLineStyle(1)),
				of("projectLineColor", f -> f.gantt.setProjectLineColor(MARK)),
				of("statusDateLineVisible", f -> f.gantt.setStatusDateLineVisible(false)),
				of("statusDateLineStyle", f -> f.gantt.setStatusDateLineStyle(1)),
				of("statusDateLineColor", f -> f.gantt.setStatusDateLineColor(MARK)),
				of("currentDateLineVisible", f -> f.gantt.setCurrentDateLineVisible(false)),
				of("currentDateLineStyle", f -> f.gantt.setCurrentDateLineStyle(1)),
				of("currentDateLineColor", f -> f.gantt.setCurrentDateLineColor(MARK)),
				of("timescaleMajorLineVisible", major),
				of("timescaleMajorLineStyle", major, f -> f.gantt.setTimescaleMajorLineStyle(7)),
				of("timescaleMajorLineColor", major, f -> f.gantt.setTimescaleMajorLineColor(MARK)),
				of("timescaleMinorLineVisible", minor),
				of("timescaleMinorLineStyle", minor, f -> f.gantt.setTimescaleMinorLineStyle(1)),
				of("timescaleMinorLineColor", minor, f -> f.gantt.setTimescaleMinorLineColor(MARK)),
				of("nonWorkingBoundaryVisible", boundary),
				of("nonWorkingBoundaryStyle", boundary, f -> f.gantt.setNonWorkingBoundaryStyle(1)),
				of("nonWorkingBoundaryColor", boundary, f -> f.gantt.setNonWorkingBoundaryColor(MARK)),
				of("baselineVisible", f -> f.gantt.setBaselineVisible(false)),
				of("criticalTasksVisible", f -> f.gantt.setCriticalTasksVisible(false)),
				of("slackVisible", f -> f.gantt.setSlackVisible(true)),
				of("slippageVisible", f -> f.gantt.setSlippageVisible(true)),
				of("ccpmBuffersVisible", Fixture::applyCriticalChain, f -> f.gantt.setCcpmBuffersVisible(true)),
				of("lateTasksVisible", f -> f.gantt.setLateTasksVisible(true)),
				of("taskPathKind,taskPathTasks",
						f -> f.gantt.setTaskPath(TaskPathAnalyzer.Kind.PREDECESSORS, List.of(f.tasks.get(4)))),
				of("trackingBarStyle", f -> f.gantt.setTrackingBarStyle(true)),
				of("barColorScheme", f -> f.gantt.setBarColorScheme(GanttBarColorScheme.GREEN)),
				// The Tracking Gantt keeps its own bar formats.
				of("formatViewName", f -> f.format(GanttBarFormatOverrides.TRACKING_VIEW),
						f -> f.gantt.setTrackingView(true)),
				of("progressLineEnabled", f -> f.gantt.setProgressLineEnabled(true)),
				of("annotationFieldId", named, f -> f.gantt.setAnnotationFieldId(Gantt.ANNOTATION_FIELD_HIDDEN)),
				of("annotationPosition", named,
						f -> f.gantt.setAnnotationPosition(GlobalPreferences.GANTT_BAR_TEXT_POSITION_LEFT)),
				of("defaultTaskBarColor", f -> f.gantt.setDefaultTaskBarColor(MARK.getRGB() & 0x00ffffff)),
				of("defaultMilestoneShape", f -> f.gantt.setDefaultMilestoneShape("SQUARE")));
	}

	@ParameterizedTest
	@MethodSource("cases")
	void aChangedSettingChangesThePrintedChart(Case setting) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = new Fixture();
			setting.prepare.accept(fixture);
			BufferedImage before = fixture.print();
			setting.change.accept(fixture);
			assertNotEquals(0, differentPixels(before, fixture.print()), setting.names + " must reach paper");
		});
	}

	@Test
	void theCurrentDateLineStandsOnTodayUntilADateIsChosen() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = new Fixture();
			fixture.project.setCurrentDate(0);
			long today = DateTime.dayFloor(fixture.project.getStart()) + 2 * DAY;
			fixture.project.setCurrentDateClock(Clock.fixed(Instant.ofEpochMilli(today), ZoneOffset.UTC));
			BufferedImage unset = fixture.print();
			fixture.gantt.setCurrentDateLineVisible(false);
			assertNotEquals(0, differentPixels(unset, fixture.print()), "a project without a chosen date shows the line");
			fixture.gantt.setCurrentDateLineVisible(true);

			fixture.project.setCurrentDate(today + 3 * DAY);
			BufferedImage chosen = fixture.print();
			assertNotEquals(0, differentPixels(unset, chosen), "the line moves to the chosen date");

			fixture.project.setCurrentDate(0);
			fixture.project.setCurrentDateClock(Clock.fixed(Instant.ofEpochMilli(today + 3 * DAY), ZoneOffset.UTC));
			assertEquals(0, differentPixels(chosen, fixture.print()), "today and the chosen day are the same place");
		});
	}

	@Test
	void everySettingHasACaseSoANewOneCannotSkipPrinting() {
		Set<String> covered = new TreeSet<>();
		cases().forEach(c -> covered.addAll(Arrays.asList(c.names.split(","))));
		Set<String> declared = new TreeSet<>(Arrays.stream(GanttViewSettings.class.getRecordComponents())
				.map(RecordComponent::getName).toList());
		assertEquals(declared, covered);
	}

	@Test
	void aBarFormattedByHandIsPrintedWithThatFormat() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = new Fixture();
			BufferedImage before = fixture.print();
			fixture.format(GanttBarFormatOverrides.STANDARD_VIEW);
			assertNotEquals(0, differentPixels(before, fixture.print()));
		});
	}

	@Test
	void aProgressLineOfTheProjectIsPrinted() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = new Fixture();
			BufferedImage before = fixture.print();
			fixture.project.setProgressLineSettings(new ProgressLineSettings(true,
					ProgressLineSettings.ReferenceDate.STATUS_DATE, true, 1, ProgressLineSettings.IntervalUnit.WEEK));
			assertNotEquals(0, differentPixels(before, fixture.print()));
		});
	}

	@Test
	void selectedRowsAreNotPrinted() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = new Fixture();
			BufferedImage before = fixture.print();
			var projection = fixture.gantt.getCache().getVisibleNodes().getProjectionIndex();
			Set<ProjectionRowKey> selected = Set.of(projection.keyAt(1), projection.keyAt(2));
			fixture.gantt.setHighlightedRowKeys(selected);
			assertEquals(2, fixture.gantt.getHighlightedRows().size());
			assertEquals(0, differentPixels(before, fixture.print()));
		});
	}

	@Test
	void anUnformattedChartPrintsAsItDidWithoutTheSettings() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = new Fixture();
			assertEquals(0, differentPixels(fixture.print(null), fixture.print()));
		});
	}

	@Test
	void theDarkThemePrintsTheSameAsTheLightTheme() throws Exception {
		var originalLookAndFeel = UIManager.getLookAndFeel();
		boolean originalDark = FlatUiSupport.isDarkTheme();
		try {
			SwingUtilities.invokeAndWait(() -> {
				Supplier<BufferedImage> formatted = () -> {
					Fixture fixture = new Fixture();
					cases().filter(c -> !c.names.equals("formatViewName") && !c.names.startsWith("annotation")
							&& !c.names.endsWith("Color") && !c.names.equals("barColorScheme")).forEach(c -> {
								c.prepare.accept(fixture);
								if (!c.names.endsWith("Visible") || c.names.startsWith("slack")
										|| c.names.startsWith("slippage") || c.names.startsWith("ccpm") || c.names.startsWith("late"))
									c.change.accept(fixture);
							});
					return fixture.print();
				};
				FlatLafSupport.reapplyLookAndFeel(false);
				BufferedImage light = formatted.get();
				FlatLafSupport.reapplyLookAndFeel(true);
				assertEquals(0, differentPixels(light, formatted.get()));
			});
		} finally {
			FlatLafSupport.reapplyLookAndFeel(originalDark);
			UIManager.setLookAndFeel(originalLookAndFeel);
		}
	}

	private static int differentPixels(BufferedImage first, BufferedImage second) {
		if (first.getWidth() != second.getWidth() || first.getHeight() != second.getHeight())
			return Integer.MAX_VALUE;
		int different = 0;
		for (int y = 0; y < first.getHeight(); y++)
			for (int x = 0; x < first.getWidth(); x++)
				if (first.getRGB(x, y) != second.getRGB(x, y))
					different++;
		return different;
	}

	/** A live chart and its project: a summary, a critical chain, a task with slack, a milestone and a baseline. */
	private static final class Fixture {
		final Project project;
		final List<NormalTask> tasks = new ArrayList<>();
		final Gantt gantt;
		private final Map<String, NodeModelCache> caches = new LinkedHashMap<>();

		Fixture() {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			project = Project.createProject(ResourcePool.createRourcePool("print-settings", undo), undo);
			project.initialize(false, false);
			for (String name : List.of("Phase", "Design", "Side work", "Build", "Release")) {
				NormalTask task = project.createScriptedTask();
				task.setName(name);
				project.connectTask(task);
				project.getTaskOutlines().addToAll(task, null);
				tasks.add(task);
			}
			tasks.get(1).setDuration(Duration.getInstance(5, TimeUnit.DAYS));
			tasks.get(2).setDuration(Duration.getInstance(1, TimeUnit.DAYS));
			tasks.get(3).setDuration(Duration.getInstance(4, TimeUnit.DAYS));
			tasks.get(4).setDuration(Duration.getInstance(0, TimeUnit.DAYS));
			try {
				project.getTaskModel().indent(List.of((Node) project.getTaskModel().search(tasks.get(1)),
						(Node) project.getTaskModel().search(tasks.get(2))), 1, NodeModel.SILENT);
				DependencyService.getInstance().newDependency(tasks.get(1), tasks.get(3), DependencyType.FS, 0, null);
				DependencyService.getInstance().newDependency(tasks.get(3), tasks.get(4), DependencyType.FS, 0, null);
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
			project.recalculate();
			project.saveCurrentToSnapshot(Snapshottable.BASELINE, true, null);
			// Later than planned: slippage, and a late task against the baseline.
			tasks.get(1).setDuration(Duration.getInstance(8, TimeUnit.DAYS));
			tasks.get(1).setPercentComplete(0.25);
			project.recalculate();
			project.setStatusDate(project.getStart() + 6 * DAY);
			project.setCurrentDate(project.getStart() + 3 * DAY);
			gantt = new Gantt(project, "Gantt");
			gantt.setCache(cache("screen"));
		}

		void format(String viewName) {
			for (NormalTask task : tasks)
				project.getGanttBarFormatOverrides().set(viewName, task.getUniqueId(),
						new GanttBarFormatOverrides.BarFormat(0xFF00FF, 0xFF00FF, 0xFF00FF));
		}

		void applyCriticalChain() {
			CriticalChainService service = new CriticalChainService();
			service.settings(project).setEnabled(true);
			service.apply(project, null);
		}

		private NodeModelCache cache(String view) {
			var source = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(source, view, null);
			cache.update();
			return cache;
		}

		BufferedImage print() {
			return print(gantt.getViewSettings());
		}

		/** Every page, painted by the copy the printer, PDF and image outputs use. */
		BufferedImage print(GanttViewSettings settings) {
			GanttSVGRenderer renderer = new GanttSVGRenderer();
			renderer.init(project, cache("OfflineGantt" + caches.size()), null, null, -1, true);
			renderer.getParams().setSupportLeftAndRightParts(true);
			if (settings != null)
				renderer.setViewSettings(settings);
			GraphPageable document = new GraphPageable(renderer, false, false, new PrintService[0], null);
			try {
				ViewPrintable pages = document.getSafePrintable();
				pages.setPageFormat(document.getSafePageFormat());
				pages.update();
				int width = (int) pages.getPageFormat().getWidth();
				int height = (int) pages.getPageFormat().getHeight();
				BufferedImage image = new BufferedImage(width * pages.getNumberOfPages(), height,
						BufferedImage.TYPE_INT_RGB);
				Graphics2D graphics = image.createGraphics();
				graphics.setColor(Color.WHITE);
				graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
				for (int page = 0; page < pages.getNumberOfPages(); page++) {
					Graphics2D paper = (Graphics2D) graphics.create(page * width, 0, width, height);
					try {
						pages.print(paper, page);
					} catch (PrinterException failure) {
						throw new AssertionError(failure);
					} finally {
						paper.dispose();
					}
				}
				graphics.dispose();
				return image;
			} finally {
				document.cleanUp();
			}
		}
	}
}
