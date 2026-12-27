/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.io.File;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.prefs.Preferences;
import java.util.zip.ZipFile;
import java.time.LocalTime;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.FutureTask;

import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JOptionPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Duration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.MicrosoftImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.options.CalendarOption;
import com.microproject.ui.dialog.ProjectDialog;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.dialog.WelcomeDialog;
import com.microproject.ui.dialog.options.CalendarDialogBox;
import com.microproject.ui.dialog.util.ExtDateField;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;
import com.microproject.util.Alert;
import com.microproject.util.Environment;
import com.microproject.testsupport.FilePreferencesFactory;

class NewProjectCalendarDefaultsGuiAcceptanceTest {
	private static final LocalTime FIRST = LocalTime.of(8, 30, 25);
	private static final LocalTime LAST = LocalTime.of(16, 15, 45);

	@Test
	void physicalFileNewAndNoDialogUseTheSessionSnapshotInsteadOfTheActiveDocument() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a desktop");
		CalendarOption previous = CalendarOption.getDefaultInstance();
		CalendarOption active = CalendarOption.getInstance();
		CalendarOption desired = previous.copy();
		desired.setHoursPerDay(6.25D);
		desired.setHoursPerWeek(38.75D);
		desired.setDaysPerMonth(21D);
		desired.setDefaultStartTime(clock(FIRST));
		desired.setDefaultEndTime(clock(LAST));
		CalendarOption.setDefaultInstance(desired);
		Project unrelated = fixture("Active other calendar");
		CalendarOption unrelatedOptions = desired.copy();
		unrelatedOptions.setHoursPerDay(7D);
		unrelatedOptions.setDefaultStartHour(10);
		unrelatedOptions.setDefaultEndHour(15);
		unrelated.setCalendarOption(unrelatedOptions);
		ProjectFactory.getInstance().addProject(unrelated, false, false);
		try (GuiProjectWindow app = GuiProjectWindow.open(unrelated)) {
			ProjectDialog modal = physicalNew(app);
			try {
				assertEquals(FIRST, edt(() -> modelClock(modal.getForm().getStartDate())),
					"warm physical File > New must use session default, not the active 10:00 clock");
				enterProjectName(app.robot(), modal, "newforward");
				click(app.robot(), edt(() -> GuiAcceptanceSupport.findShowingButtonByText(modal,
					com.microproject.i18n.Messages.getString("ButtonText.OK"))));
				GuiAcceptanceSupport.await(() -> edtUnchecked(() -> {
					Project current = GraphicManager.getProject();
					return current != null && "newforward".equals(current.getName()) && current != unrelated && !modal.isShowing();
				}),
					"warm File > New did not create its own document");
				Project created = edt(GraphicManager::getProject);
				assertNotSame(unrelated, created);
				assertEquals("newforward", created.getName());
				assertCreation(created);

				assertTrue(edt(() -> app.manager().doNewProjectNoDialog(null)));
				GuiAcceptanceSupport.await(() -> edtUnchecked(() -> {
					Project current = GraphicManager.getProject();
					return current != null && current != created;
				}),
					"no-dialog creation did not create a separate document");
				assertCreation(edt(GraphicManager::getProject));

				edt(() -> {
					app.manager().switchToProject(unrelated.getUniqueId());
					return null;
				});
				assertSame(unrelated, edt(GraphicManager::getProject));
				ProjectDialog backwards = physicalNew(app);
				try {
					long tuesday = LocalDate.of(2031, 5, 13).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
					click(app.robot(), edt(() -> (AbstractButton) control(backwards, "forward")));
					edt(() -> {
						((ExtDateField) control(backwards, "startDateChooser")).setValue(DateTime.fromGmt(new Date(tuesday)));
						return null;
					});
					// The forward document remains open. A duplicate name invokes the intentional replacement confirmation.
					enterProjectName(app.robot(), backwards, "newbackward");
					click(app.robot(), edt(() -> GuiAcceptanceSupport.findShowingButtonByText(backwards,
						Messages.getString("ButtonText.OK"))));
					try {
						GuiAcceptanceSupport.await(() -> edtUnchecked(() -> {
							Project current = GraphicManager.getProject();
							return current != null && current != unrelated && current != created
								&& "newbackward".equals(current.getName()) && !backwards.isShowing();
						}), "backward-scheduled physical New did not create its own named document");
					} catch (AssertionError failure) {
						throw new AssertionError("backward-scheduled physical New: " + edt(() -> creationState(backwards)), failure);
					}
					assertNotSame(created, edt(GraphicManager::getProject));
					assertEquals("newbackward", edt(() -> GraphicManager.getProject().getName()));
					assertFalse(edt(() -> GraphicManager.getProject().isForward()));
					assertEquals(tuesday + LAST.toSecondOfDay() * 1000L, edt(() -> GraphicManager.getProject().getFinishDate()));
				} finally {
					edt(() -> { if (backwards.isShowing()) backwards.dispose(); return null; });
				}

				edt(() -> {
					app.manager().switchToProject(unrelated.getUniqueId());
					return null;
				});
				assertSame(unrelated, edt(GraphicManager::getProject));
				SwingUtilities.invokeLater(app.manager()::doWelcomeDialog);
				GuiAcceptanceSupport.await(() -> edtUnchecked(NewProjectCalendarDefaultsGuiAcceptanceTest::welcome) != null,
					"Welcome did not show its template chooser");
				WelcomeDialog picker = edt(NewProjectCalendarDefaultsGuiAcceptanceTest::welcome);
				click(app.robot(), edt(() -> GuiAcceptanceSupport.findShowingButtonByText(picker,
					UsabilityStrings.text("welcome.createTemplate"))));
				GuiAcceptanceSupport.await(() -> edtUnchecked(() -> {
					Project current = GraphicManager.getProject();
					return current != null && current != unrelated && !picker.isShowing();
				}), "Welcome template did not make a document");
				Project template = edt(GraphicManager::getProject);
				assertCreation(template);
				var planning = template.getTaskList().stream()
					.filter(task -> UsabilityStrings.text("template.basic.planning").equals(task.getName()))
					.findFirst().orElseThrow();
				assertEquals(2L * 375L * 60_000L, planning.getDuration(),
					"template days must use its own project duration, not the active other document");
			} finally {
				edt(() -> { if (modal.isShowing()) modal.dispose(); return null; });
			}
		} finally {
			CalendarOption.setDefaultInstance(previous);
			CalendarOption.setInstance(active);
		}
	}

	@Test
	void realSetAsDefaultAndCancelSurvivesFreshJvmThenPhysicalNew(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "requires a desktop");
		Path preferences = Files.createDirectory(temp.resolve("isolated-gui-preferences"));
		child(temp, preferences, "write", "UTC");
		child(temp, preferences, "read", "Asia/Tokyo");
	}

	private static void child(Path temp, Path preferences, String action, String zone) throws Exception {
		String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		Path log = temp.resolve(action + ".log");
		var cp = new LinkedHashSet<String>();
		for (ClassLoader loader = NewProjectCalendarDefaultsGuiAcceptanceTest.class.getClassLoader();
				loader != null; loader = loader.getParent()) {
			if (loader instanceof URLClassLoader urls)
				for (var url : urls.getURLs())
					if ("file".equals(url.getProtocol())) cp.add(Path.of(url.toURI()).toString());
		}
		cp.add(System.getProperty("java.class.path"));
		var builder = new ProcessBuilder(java, "-Djava.awt.headless=false", "-Duser.timezone=" + zone,
			"-Duser.language=en", "-Duser.country=US", "-Duser.home=" + preferences,
			"-Dmicroproject.project.dir=" + projectRoot(),
			"-Djava.util.prefs.PreferencesFactory=" + FilePreferencesFactory.class.getName(),
			"-D" + FilePreferencesFactory.ROOT_PROPERTY + "=" + preferences, "-cp", String.join(File.pathSeparator, cp),
			NewProjectCalendarDefaultsGuiAcceptanceTest.class.getName(), action, temp.toString());
		builder.environment().remove("JAVA_TOOL_OPTIONS");
		Process child = builder.redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try {
			assertTrue(child.waitFor(60, TimeUnit.SECONDS), "GUI child did not exit: " + action);
			String raw = Files.readString(log);
			assertEquals(0, child.exitValue(), raw);
			assertTrue(raw.contains("CALENDAR_GUI_CHILD_OK " + action), raw);
		} finally {
			if (child.isAlive()) child.destroyForcibly();
		}
	}

	public static void main(String[] args) {
		try {
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			Alert.setPresenter(new SwingAlertPresenter());
			runFreshDesktop(args[0], Path.of(args[1]));
			System.out.println("CALENDAR_GUI_CHILD_OK " + args[0]);
			System.exit(0);
		} catch (Throwable failure) {
			failure.printStackTrace();
			System.exit(1);
		}
	}

	private static void runFreshDesktop(String action, Path temp) throws Exception {
		long customDuration = Duration.setAsEstimated(12_345_678L, true);
		Project unrelated = fixture("Other calendar remains 10:00");
		CalendarOption other = CalendarOption.getNewInstance();
		other.setHoursPerDay(7D);
		other.setDefaultStartHour(10);
		other.setDefaultEndHour(15);
		unrelated.setCalendarOption(other);
		ProjectFactory.getInstance().addProject(unrelated, false, false);
		try (GuiProjectWindow app = GuiProjectWindow.open(unrelated)) {
			if (action.equals("write")) {
				var initial = CalendarOption.getDefaultInstance();
				assertEquals(8D, initial.getHoursPerDay());
				initial.setDefaultDuration(customDuration);
				initial.setAddedCalendarTimeIsNonStop(true);
				SwingUtilities.invokeLater(() -> app.manager().doCalendarOptionsDialog());
				GuiAcceptanceSupport.await(() -> edtUnchecked(NewProjectCalendarDefaultsGuiAcceptanceTest::calendarDialog) != null,
					"real calendar options dialog did not open");
				var modal = edt(NewProjectCalendarDefaultsGuiAcceptanceTest::calendarDialog);
				edt(() -> {
					((JSpinner) control(modal, "hoursPerDay")).setValue(6.25D);
					((JSpinner) control(modal, "hoursPerWeek")).setValue(38.75D);
					((JSpinner) control(modal, "daysPerMonth")).setValue(21D);
					((JTextField) control(modal, "startTime")).setText("08:30:25.125");
					((JTextField) control(modal, "endTime")).setText(LAST.toString());
					((JComboBox<?>) control(modal, "weekStart")).setSelectedIndex(4);
					((JComboBox<?>) control(modal, "fiscalYearStart")).setSelectedIndex(11);
					((AbstractButton) control(modal, "showTimeInDates")).setSelected(true);
					return null;
				});
				var explicitDefault = edt(() -> GuiAcceptanceSupport.findShowingButtonByText(modal,
					Messages.getString("CalendarDialogBox.SetAsDefault")));
				click(app.robot(), explicitDefault);
				String invalid = Messages.getString("CalendarDialogBox.DefaultsInvalid");
				GuiAcceptanceSupport.await(() -> edtUnchecked(() -> messagePopup(invalid)) != null,
					"unsupported subsecond choice did not get a visible failed-save message");
				assertEquals(LocalTime.of(8, 0), CalendarOption.captureNewProjectDefaults().startTime());
				assertFalse(Preferences.userRoot().nodeExists("/com/microproject/options/calendar-defaults"),
					"invalid explicit save must not write calendar preferences");
				var popup = edt(() -> messagePopup(invalid));
				click(app.robot(), edt(() -> UiComponentWalker.flatten(popup).stream()
					.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
					.filter(AbstractButton::isShowing).findFirst().orElse(null)));
				edt(() -> {
					((JTextField) control(modal, "startTime")).setText(FIRST.toString());
					return null;
				});
				click(app.robot(), explicitDefault);
				click(app.robot(), edt(() -> GuiAcceptanceSupport.findShowingButtonByText(modal,
					Messages.getString("ButtonText.Cancel"))));
				assertSame(other, unrelated.getCalendarOption());
				assertSame(other, CalendarOption.getInstance());
				assertEquals(FIRST, CalendarOption.captureNewProjectDefaults().startTime());

				// A later plain OK on the projectless form takes effect now, but not in the next JVM.
				edt(() -> {
					unrelated.setDirty(false);
					unrelated.setGroupDirty(false);
					app.manager().closeProject(unrelated);
					return null;
				});
				GuiAcceptanceSupport.await(() -> edtUnchecked(app.manager()::getCurrentFrame) == null,
					"the explicit-default source project did not close");
				SwingUtilities.invokeLater(app.manager()::doCalendarOptionsDialog);
				GuiAcceptanceSupport.await(() -> edtUnchecked(NewProjectCalendarDefaultsGuiAcceptanceTest::calendarDialog) != null,
					"no-project calendar options did not open");
				var sessionModal = edt(NewProjectCalendarDefaultsGuiAcceptanceTest::calendarDialog);
				edt(() -> {
					((JTextField) control(sessionModal, "startTime")).setText("09:45");
					return null;
				});
				click(app.robot(), edt(() -> GuiAcceptanceSupport.findShowingButtonByText(sessionModal,
					Messages.getString("ButtonText.OK"))));
				GuiAcceptanceSupport.await(() -> LocalTime.of(9, 45).equals(CalendarOption.captureNewProjectDefaults().startTime()),
					"plain OK did not change the current session's clock");
			} else {
				var defaults = CalendarOption.captureNewProjectDefaults();
				assertEquals(customDuration, defaults.calendar().getDefaultDuration());
				assertEquals(Calendar.FRIDAY, defaults.calendar().getWeekStartsOn());
				assertEquals(12, defaults.calendar().getFiscalYearStartsIn());
				assertTrue(defaults.calendar().isShowTimeInDates());
				assertTrue(defaults.calendar().isAddedCalendarTimeIsNonStop());
				assertPriorFileUsesOwnCalendar(unrelated, temp);
				ProjectDialog modal = physicalNew(app);
				assertEquals(FIRST, edt(() -> modelClock(modal.getForm().getStartDate())));
				enterProjectName(app.robot(), modal);
				click(app.robot(), edt(() -> GuiAcceptanceSupport.findShowingButtonByText(modal, Messages.getString("ButtonText.OK"))));
				GuiAcceptanceSupport.await(() -> edtUnchecked(() -> {
					Project current = GraphicManager.getProject();
					return current != null && current != unrelated && !modal.isShowing();
				}),
					"fresh process File > New did not create the document");
				Project created = edt(GraphicManager::getProject);
				assertCreation(created);

				// The serialized header is project-owned even when a different converter is active.
				edt(() -> { Project.activateCalendarOption(unrelated); return null; });
				Path file = temp.resolve("new-defaults.mpo");
				var writer = new MpoFileImporter();
				writer.setProject(created);
				writer.setFileName(file.toString());
				writer.exportFile();
				var original = Files.readAllBytes(file);
				var reader = new MpoFileImporter();
				reader.setProjectFactory(ProjectFactory.getInstance());
				reader.setFileName(file.toString());
				reader.importFile();
				Project reopened = reader.getProject();
				assertEquals(FIRST, reopened.getDefaultStartTime());
				assertEquals(LAST, reopened.getDefaultFinishTime());
				assertEquals(created.getDurationDefaults(), reopened.getDurationDefaults());
				assertTrue(java.util.Arrays.equals(original, Files.readAllBytes(file)));
			}
		}
	}

	private static void assertPriorFileUsesOwnCalendar(Project active, Path temp) throws Exception {
		Path previousWriterFile = projectRoot().resolve("samples/CCPM sample English.mpo");
		byte[] archive = Files.readAllBytes(previousWriterFile);
		Path readOnly = Files.write(temp.resolve("prior-writer-read-only.mpo"), archive);
		assertTrue(readOnly.toFile().setReadOnly());
		try {
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(readOnly.toString());
			reader.importFile();
			Project prior = reader.getProject();
			assertPriorCalendar(prior, true);
			assertTrue(java.util.Arrays.equals(archive, Files.readAllBytes(readOnly)));

			byte[] raw;
			try (ZipFile zip = new ZipFile(readOnly.toFile());
					var source = zip.getInputStream(zip.getEntry("content.xml"))) {
				raw = source.readAllBytes();
			}
			Path xml = Files.write(temp.resolve("prior-writer.xml"), raw);
			var microsoft = new MicrosoftImporter();
			microsoft.setProjectFactory(ProjectFactory.getInstance());
			microsoft.setFileName(xml.toString());
			microsoft.importFile();
			assertPriorCalendar(microsoft.getProject(), false);
			assertTrue(java.util.Arrays.equals(raw, Files.readAllBytes(xml)));
		} finally {
			readOnly.toFile().setWritable(true);
			edt(() -> { Project.activateCalendarOption(active); return null; });
		}
	}

	private static void assertPriorCalendar(Project previous, boolean nativeFile) throws Exception {
		edt(() -> { Project.activateCalendarOption(previous); return null; });
		assertEquals(480D, previous.getDurationDefaults().minutesPerDay());
		assertEquals(8D, CalendarOption.getInstance().getHoursPerDay(),
			"activation must keep the prior file's converter rather than the persisted 6.25h template");
		assertEquals(LocalTime.of(8, 0), previous.getDefaultStartTime());
		assertEquals(LocalTime.of(17, 0), previous.getDefaultFinishTime());
		var task = previous.getTaskList().stream().filter(t -> "Requirements".equals(t.getName()))
			.findFirst().orElseThrow();
		assertEquals(Math.round(task.getEffectiveWorkCalendar().compare(task.getEnd(), task.getStart(), true) / 3.0),
			task.getElapsedDuration());
		if (nativeFile) assertEquals(673_200_000L, task.getElapsedDuration());
	}

	private static Path projectRoot() {
		Path root = Path.of(System.getProperty("microproject.project.dir", ".")).toAbsolutePath();
		while (root != null && !Files.isDirectory(root.resolve("samples"))) root = root.getParent();
		if (root == null) throw new IllegalStateException("repository sample directory not found");
		return root;
	}

	private static WelcomeDialog welcome() {
		for (Window window : Window.getWindows())
			if (window instanceof WelcomeDialog dialog && dialog.isShowing()) return dialog;
		return null;
	}

	private static Window messagePopup(String message) {
		for (Window window : Window.getWindows()) {
			if (window.isShowing() && UiComponentWalker.flatten(window).stream()
				.filter(JOptionPane.class::isInstance).map(JOptionPane.class::cast)
				.anyMatch(pane -> message.equals(pane.getMessage()))) return window;
		}
		return null;
	}

	private static CalendarDialogBox calendarDialog() {
		for (Window window : Window.getWindows())
			if (window instanceof CalendarDialogBox modal && modal.isShowing()) return modal;
		return null;
	}

	private static Object control(Object target, String name) throws ReflectiveOperationException {
		var field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return field.get(target);
	}

	static ProjectDialog physicalNew(GuiProjectWindow app) throws Exception {
		edt(() -> {
			Project current = GraphicManager.getProject();
			if (current != null) { current.setDirty(false); current.setGroupDirty(false); }
			return null;
		});
		edt(() -> {
			app.manager().getFrame().toFront();
			return null;
		});
		if (edt(() -> visibleButton(app.manager().getFrame(), null, "officeBackstageNav-new")) == null) {
			var title = MenuDefinitionSupport.menuBundle(java.util.Locale.getDefault()).getString("FileRibbonTask.title");
			click(app.robot(), edt(() -> visibleButton(app.manager().getFrame(), title, null)));
		}
		GuiAcceptanceSupport.await(() -> edtUnchecked(() -> visibleButton(app.manager().getFrame(), null, "officeBackstageNav-new")) != null,
			"File did not show Backstage New");
		click(app.robot(), edt(() -> visibleButton(app.manager().getFrame(), null, "officeBackstageNav-new")));
		GuiAcceptanceSupport.await(() -> edtUnchecked(() -> visibleButton(app.manager().getFrame(), null,
			"officeBackstageCommand-RibbonNewProject")) != null, "Backstage did not show its New Project command");
		click(app.robot(), edt(() -> visibleButton(app.manager().getFrame(), null, "officeBackstageCommand-RibbonNewProject")));
		GuiAcceptanceSupport.await(() -> edtUnchecked(NewProjectCalendarDefaultsGuiAcceptanceTest::showingProjectDialog) != null,
			"Robot New Project click failed to open the real dialog");
		return edt(NewProjectCalendarDefaultsGuiAcceptanceTest::showingProjectDialog);
	}

	private static String creationState(ProjectDialog dialog) {
		Project current = GraphicManager.getProject();
		var focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager();
		var windows = java.util.Arrays.stream(Window.getWindows()).filter(Window::isShowing)
			.map(w -> w.getClass().getName() + "[title=" + (w instanceof java.awt.Dialog d ? d.getTitle()
				: w instanceof java.awt.Frame f ? f.getTitle() : "") + ",bounds=" + w.getBounds()
				+ ",labels=" + UiComponentWalker.flatten(w).stream().filter(javax.swing.JLabel.class::isInstance)
					.map(javax.swing.JLabel.class::cast).map(javax.swing.JLabel::getText).filter(java.util.Objects::nonNull)
					.limit(12).toList() + "]").toList();
		return "dialogShowing=" + dialog.isShowing() + ", current=" + (current == null ? "none" : current.getName()
			+ "/" + current.getUniqueId() + "/forward=" + current.isForward()) + ", focusOwner=" + focus.getFocusOwner()
			+ ", activeWindow=" + focus.getActiveWindow() + ", showingWindows=" + windows;
	}

	private static void enterProjectName(Robot robot, ProjectDialog dialog) throws Exception {
		enterProjectName(robot, dialog, "new");
	}

	private static void enterProjectName(Robot robot, ProjectDialog dialog, String value) throws Exception {
		var field = edt(() -> (JTextField) control(dialog, "name"));
		var position = edt(field::getLocationOnScreen);
		robot.mouseMove(position.x + 12, position.y + field.getHeight() / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		int modifier = (java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()
			& InputEvent.META_DOWN_MASK) != 0 ? java.awt.event.KeyEvent.VK_META : java.awt.event.KeyEvent.VK_CONTROL;
		robot.keyPress(modifier);
		robot.keyPress(java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(modifier);
		for (char character : value.toCharArray()) {
			int key = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(character);
			robot.keyPress(key);
			robot.keyRelease(key);
		}
		robot.waitForIdle();
		assertEquals(value, edt(field::getText));
	}

	static AbstractButton visibleButton(Component root, String label, String name) {
		return UiComponentWalker.flatten(root).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(AbstractButton::isShowing)
			.filter(b -> label == null ? name.equals(b.getName()) : label.equals(b.getText()))
			.findFirst().orElse(null);
	}

	static void click(Robot robot, AbstractButton button) throws Exception {
		assertTrue(button != null && button.isShowing() && button.isEnabled(), "input target must be visible and enabled");
		var position = edt(button::getLocationOnScreen);
		robot.mouseMove(position.x + button.getWidth() / 2, position.y + button.getHeight() / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static ProjectDialog showingProjectDialog() {
		for (Window window : Window.getWindows()) {
			if (window instanceof ProjectDialog modal && modal.isShowing()) return modal;
		}
		return null;
	}

	static <T> T edt(Callable<T> operation) throws Exception {
		if (SwingUtilities.isEventDispatchThread()) return operation.call();
		var task = new FutureTask<>(operation);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}

	static <T> T edtUnchecked(Callable<T> operation) {
		try { return edt(operation); }
		catch (Exception failure) { throw new AssertionError(failure); }
	}

	private static Project fixture(String title) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Warm default test", undo), undo);
		project.initialize(false, false);
		project.setName(title);
		return project;
	}

	private static java.util.GregorianCalendar clock(LocalTime time) {
		var calendar = DateTime.calendarInstance();
		calendar.set(java.util.Calendar.HOUR_OF_DAY, time.getHour());
		calendar.set(java.util.Calendar.MINUTE, time.getMinute());
		calendar.set(java.util.Calendar.SECOND, time.getSecond());
		calendar.set(java.util.Calendar.MILLISECOND, 0);
		return calendar;
	}

	private static LocalTime modelClock(long time) {
		return Instant.ofEpochMilli(time).atOffset(ZoneOffset.UTC).toLocalTime();
	}

	private static void assertCreation(Project p) {
		assertEquals(FIRST, p.getDefaultStartTime());
		assertEquals(LAST, p.getDefaultFinishTime());
		assertEquals(375D, p.getDurationDefaults().minutesPerDay());
		assertEquals(2325D, p.getDurationDefaults().minutesPerWeek());
		assertEquals(21D, p.getDurationDefaults().daysPerMonth());
		long chosen = CalendarOption.captureNewProjectDefaults().applyClock(DateTime.midnightToday(), true);
		assertEquals(p.getEffectiveWorkCalendar().adjustInsideCalendar(chosen, false), p.getStartDate());
	}
}
