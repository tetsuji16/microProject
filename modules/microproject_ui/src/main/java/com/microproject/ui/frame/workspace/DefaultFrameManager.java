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
package com.microproject.ui.frame.workspace;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.Rectangle;
import java.awt.event.WindowFocusListener;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.LinkedList;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JFrame;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.RootPaneContainer;

import javax.swing.ListCellRenderer;

import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.DocumentTitles;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.application.ProjectLoadWorkflow;
import com.microproject.session.LoadOptions;
import com.microproject.i18n.Messages;
import com.microproject.ui.shell.MicroProjectShell;
import com.microproject.ui.shell.WindowBoundsSupport;
import com.microproject.util.Alert;
import com.microproject.workspace.WorkspaceSetting;

public class DefaultFrameManager implements FrameManager {
	private static final long serialVersionUID = -1835326043838730651L;
	public static final int SPLIT_EAST_WEST_SOUTH_NORTH = 0;
	Container container;
	Container emptyPanel;

	JComboBox<Object> projectComboBox;
	JPanel projectComboPanel;
	NamedFrame previous = null;
	GraphicManager graphicManager;
	private FrameWorkspace workspace;
	private JPanel arrangedFrames;
	/** Independent desktop hosts for documents after the primary project. */
	private final Map<NamedFrame, JFrame> documentWindows = new LinkedHashMap<>();
	private final Map<Window, WindowFocusListener> documentWindowFocusListeners = new LinkedHashMap<>();
	/** The document retained in the application's primary ribbon frame. */
	private boolean changingProjectSelection;
	/** The windows of a restored workspace appear together. The one to activate is chosen when all of them are there. */
	private boolean restoringWorkspace;
	private NamedFrame primaryFrame;
	private Window primaryWindow;
	private WindowFocusListener primaryWindowFocusListener;
	private WindowArrangement currentArrangement = WindowArrangement.SINGLE;
	public DefaultFrameManager(Container container, Container emptyPanel, GraphicManager graphicManager) {
		this.container = container;
		this.emptyPanel = emptyPanel;
		this.graphicManager = graphicManager;
		projectComboPanel = new JPanel();
		projectComboPanel.setVisible(false);
		GraphicManager.getInstance().getLafManager().setColorScheme(projectComboPanel);
	}
	@Override
	public void cleanUp() {
		for (Object frame : getAllFrames()) {
			((DocumentFrame)frame).cleanUp();
		}
		projectComboBox.removeAll();
		for (Map.Entry<Window, WindowFocusListener> entry : documentWindowFocusListeners.entrySet())
			entry.getKey().removeWindowFocusListener(entry.getValue());
		documentWindowFocusListeners.clear();
		uninstallPrimaryWindowActivation();
		for (JFrame documentWindow : documentWindows.values())
			documentWindow.dispose();
		documentWindows.clear();
		container = null;
		emptyPanel = null;
		previous = null;
		primaryFrame = null;
		workspace = null;
		graphicManager = null;
	}

	/** Whether this workspace still owns a live UI container. */
	@Override
	public boolean isActive() {
		return container != null && graphicManager != null;
	}

	protected class FrameComboBoxModel extends DefaultComboBoxModel<Object>{
		private static final long serialVersionUID = -3521326100861179950L;

		public FrameComboBoxModel(){
			super();
		}
		public void update(){
			fireContentsChanged(this, -1, -1);
		}
		public void addElement(Object anObject) {
			super.addElement(anObject);
		}
	}

	private final JComboBox<Object> getProjectComboBox() {
		if (projectComboBox == null) {
			projectComboBox = new JComboBox<>(new FrameComboBoxModel());
			projectComboBox.setName("openProjectSelector");
			projectComboBox.setToolTipText(Messages.getString("DefaultFrameManager.Project")); //$NON-NLS-1$
			projectComboBox.setMinimumSize(new Dimension(100,28));
			projectComboBox.setMaximumSize(new Dimension(300,28));
			projectComboBox.setPreferredSize(new Dimension(140,28));
			projectComboBox.setRenderer(new ProjectWindowRenderer());
			projectComboPanel.setVisible(false);

			projectComboBox.addActionListener(new ActionListener() {
				public void actionPerformed(ActionEvent e) {
					NamedFrame frame = (NamedFrame)projectComboBox.getSelectedItem();
					if (changingProjectSelection || frame == null || frame == previous)
						return;
					// Let the document owner resolve the old draft before changing active frame.
					if (frame instanceof DocumentFrame) {
						try {
							frame.fireNamedFrameActivated(new NamedFrameEvent(frame));
						} finally {
							setProjectComboSelection(previous);
						}
					} else {
						activateFrame(frame);
						frame.fireNamedFrameActivated(new NamedFrameEvent(frame));
					}
				}});
			projectComboPanel.add(projectComboBox);
			projectComboPanel.add(createArrangementButton());

		}
		return projectComboBox;
	}

	private void setProjectComboSelection(NamedFrame frame) {
		boolean wasChanging = changingProjectSelection;
		changingProjectSelection = true;
		try { getProjectComboBox().setSelectedItem(frame); }
		finally { changingProjectSelection = wasChanging; }
	}

	private JButton createArrangementButton() {
		JButton button = new JButton(Messages.getString("Message.projectWindowsButton"));
		button.setName("windowArrangementMenu");
		button.setMargin(new Insets(2, 7, 2, 7));
		button.setToolTipText(Messages.getString("Message.projectWindowsTooltip"));
		JPopupMenu popup = new JPopupMenu();
		addArrangementItem(popup, "Arrange All (tile)", WindowArrangement.TILE);
		addArrangementItem(popup, "Arrange Horizontally", WindowArrangement.HORIZONTAL);
		addArrangementItem(popup, "Arrange Vertically", WindowArrangement.VERTICAL);
		addArrangementItem(popup, "Cascade Windows", WindowArrangement.CASCADE);
		popup.addSeparator();
		JMenuItem single = new JMenuItem("Show Active Project Only");
		single.setName("showActiveProjectOnly");
		single.addActionListener(event -> arrangeAll(WindowArrangement.SINGLE));
		popup.add(single);
		button.addActionListener(com.microproject.ui.ribbon.SwingRibbonFactory.createPopupToggle(button, popup,
			() -> popup.show(button, 0, button.getHeight())));
		return button;
	}

	private void addArrangementItem(JPopupMenu popup, String label, WindowArrangement arrangement) {
		JMenuItem item = new JMenuItem(label);
		item.setName("arrange" + arrangement.name());
		item.addActionListener(event -> arrangeAll(arrangement));
		popup.add(item);
	}

	private final class ProjectWindowRenderer extends JLabel implements ListCellRenderer<Object> {
		private static final long serialVersionUID = 1L;

		@Override
		public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
				boolean selected, boolean cellHasFocus) {
			setOpaque(true);
			setBorder(javax.swing.BorderFactory.createEmptyBorder(2, 4, 2, 4));
			setBackground(selected ? list.getSelectionBackground() : list.getBackground());
			setForeground(selected ? list.getSelectionForeground() : list.getForeground());
			NamedFrame frame = value instanceof NamedFrame namedFrame ? namedFrame : null;
			String title = describeWindow(frame);
			setText(frame == previous ? "● " + title : title);
			setToolTipText(describeWindowTooltip(frame));
			return this;
		}
	}

	private String describeWindow(NamedFrame frame) {
		if (frame == null)
			return "";
		StringBuilder description = new StringBuilder();
		if (frame instanceof DocumentFrame documentFrame && documentFrame.getProject() != null) {
			description.append(DocumentTitles.windowTitle(documentFrame.getProject(), documentFrame.getTitle(), false));
		} else {
			description.append(frame.getTitle() == null ? frame.getId() : frame.getTitle());
		}
		return description.toString();
	}

	private String describeWindowTooltip(NamedFrame frame) {
		String title = describeWindow(frame);
		if (frame instanceof DocumentFrame documentFrame && documentFrame.getProject() != null) {
			String fileName = documentFrame.getProject().getFileName();
			if (fileName != null && !fileName.isBlank())
				return title + " — " + canonicalWindowPath(fileName);
		}
		return title;
	}

	private static String canonicalWindowPath(String fileName) {
		try {
			return new java.io.File(fileName).getCanonicalPath();
		} catch (java.io.IOException ignored) {
			return new java.io.File(fileName).getAbsolutePath();
		}
	}



	public void activateFrame(NamedFrame frame) {
		activateFrame(frame, true);
	}

	public void activateFrameFromWindow(NamedFrame frame) {
		activateFrame(frame, false);
	}

	private void activateFrame(NamedFrame frame, boolean requestNativeFocus) {
		if (!requestNativeFocus && frame == previous)
			return;

		JFrame documentWindow = documentWindows.get(frame);
		if (documentWindow != null) {
			if (previous != null && previous != frame)
				previous.setActive(false);
			previous = frame;
			setProjectComboSelection(frame);
			frame.setActive(true);
			if (!documentWindow.isShowing()) {
				documentWindow.setAutoRequestFocus(!restoringWorkspace);
				documentWindow.setVisible(true);
				documentWindow.setAutoRequestFocus(true);
			}
			if (requestNativeFocus && !restoringWorkspace && !documentWindow.isActive()) {
				documentWindow.toFront();
				documentWindow.requestFocus();
			}
			refreshContainer();
			updateDesktopWindowTitles();
			return;
		}
		leaveArrangeAll();
		setProjectComboSelection(frame);
		if (previous != null) {
			if (documentWindows.containsKey(previous)) {
				// A secondary desktop host stays visible when another document is
				// activated.  Hiding its child component would leave the window blank.
				previous.setActive(false);
			} else {
				container.remove(previous);
				previous.setActive(false);
				previous.setVisible(false);
			}
		} else {
			if (container != null)
				container.remove(emptyPanel);
		}
		previous = frame;
		// Independent document activation only changes the selected document;
		// its desktop geometry remains arranged. Only the embedded view is
		// actually replaced with a single document here.
		if (documentWindows.isEmpty()) currentArrangement = WindowArrangement.SINGLE;
		if (frame == null) { // happens when closing all
			refreshContainer();
			return;
		}
		container.add(frame,"Center");
		frame.setActive(true);
		frame.setVisible(true);
		refreshContainer();
		updateDesktopWindowTitles();


	}

	/** Displays open project frames using the requested MS Project-style layout. */
	@Override
	public void arrangeAll(WindowArrangement arrangement) {
		if (!documentWindows.isEmpty() && !GraphicsEnvironment.isHeadless()) {
			arrangeDesktopWindows(arrangement);
			return;
		}
		int count = getProjectComboBox().getItemCount();
		if (container == null || count == 0)
			return;
		if (arrangement == null || arrangement == WindowArrangement.SINGLE || count == 1) {
			NamedFrame active = previous != null ? previous : (NamedFrame) getProjectComboBox().getItemAt(0);
			activateFrame(active);
			return;
		}
		leaveArrangeAll();
		if (previous != null)
			container.remove(previous);
		int[] grid = gridFor(arrangement, count);
		if (grid == null) {
			arrangedFrames = new CascadePanel();
			addArrangedFrames(count);
			currentArrangement = arrangement;
			container.add(arrangedFrames, "Center");
			refreshContainer();
			return;
		}
		arrangedFrames = new JPanel(new GridLayout(grid[0], grid[1], 6, 6));
		addArrangedFrames(count);
		currentArrangement = arrangement;
		container.add(arrangedFrames, "Center");
		refreshContainer();
	}

	/** {rows, columns} for a grid arrangement of {@code count} frames; null for CASCADE, which has no grid. */
	private static int[] gridFor(WindowArrangement arrangement, int count) {
		return switch (arrangement) {
		case HORIZONTAL -> new int[] { 1, count };
		case VERTICAL -> new int[] { count, 1 };
		case TILE -> {
			int columns = (int) Math.ceil(Math.sqrt(count));
			yield new int[] { (int) Math.ceil((double) count / columns), columns };
		}
		case CASCADE -> null;
		default -> throw new IllegalStateException("Unsupported arrangement: " + arrangement);
		};
	}

	private void arrangeDesktopWindows(WindowArrangement arrangement) {
		java.util.List<Window> windows = new java.util.ArrayList<Window>();
		Window primary = container instanceof Window ? (Window) container
				: javax.swing.SwingUtilities.getWindowAncestor(container);
		if (primary != null && primary.isDisplayable()) windows.add(primary);
		windows.addAll(documentWindows.values());
		if (windows.size() < 2) return;
		if (arrangement == null || arrangement == WindowArrangement.SINGLE) {
			activateFrame(previous);
			currentArrangement = WindowArrangement.SINGLE;
			return;
		}
		Window selectedWindow = documentWindows.get(previous);
		Window active = selectedWindow != null ? selectedWindow : primary != null ? primary : windows.getFirst();
		Rectangle area = WindowBoundsSupport.usableWorkArea(active);
		Dimension normal = new Dimension();
		for (Window window : windows) {
			Dimension minimum = WindowBoundsSupport.normalArrangementMinimum(window);
			normal.width = Math.max(normal.width, minimum.width);
			normal.height = Math.max(normal.height, minimum.height);
		}
		var bounds = desktopArrangementBounds(arrangement, windows.size(), area, normal);
		if (bounds.isEmpty()) {
			// The existing windows remain reachable; do not claim a successful tile
			// when native minima would overlap them or obscure essential controls.
			Alert.warn(Messages.getString("Message.projectWindowsArrangementTooSmall"), active);
			return;
		}
		boolean restoredBackgroundWindow = windows.stream().anyMatch(window ->
			window != active
				&& window instanceof java.awt.Frame frame && frame.getExtendedState() != java.awt.Frame.NORMAL);
		for (int i = 0; i < windows.size(); i++) {
			Window window = windows.get(i);
			WindowBoundsSupport.arrangeWindow(window, bounds.get(i), window != active);
		}
		// Restoring an iconified/maximized peer can activate it in the native window
		// manager. This explicit command belongs to the original active document.
		if (restoredBackgroundWindow && active.isShowing()) {
			active.toFront();
			active.requestFocus();
		}
		flushWindowRepaints(windows);
		currentArrangement = arrangement;
	}

	/** Compact cells allow the title controls, ribbon overflow and a document work area.
	 * The regular manual resize floor remains unchanged outside an explicit arrangement. */
	private static final Dimension COMPACT_ARRANGEMENT_MINIMUM = new Dimension(400, 340);

	static java.util.List<Rectangle> desktopArrangementBounds(WindowArrangement arrangement, int count,
			Rectangle area, Dimension normal) {
		if (count < 2 || area.width <= 0 || area.height <= 0) return java.util.List.of();
		Dimension compact = COMPACT_ARRANGEMENT_MINIMUM;
		// A prior monitor fit may have lowered a native minimum; that does not make
		// a smaller-than-compact cell a usable arrangement.
		normal = new Dimension(Math.max(normal.width, compact.width), Math.max(normal.height, compact.height));
		int[] grid = gridFor(arrangement, count);
		if (grid == null) {
			// Cascade intentionally overlaps, but every window must remain in the work area
			// with a reachable title strip. Bound the step before multiplying by count.
			int step = Math.max(24, Math.min(48, Math.min(area.width, area.height) / 12));
			step = Math.min(step, Math.min((area.width - normal.width) / (count - 1),
				(area.height - normal.height) / (count - 1)));
			if (step < 24) step = Math.min(24, Math.min((area.width - compact.width) / (count - 1),
				(area.height - compact.height) / (count - 1)));
			if (step < 24) return java.util.List.of();
			var bounds = new ArrayList<Rectangle>(count);
			for (int i = 0; i < count; i++) bounds.add(new Rectangle(area.x + i * step, area.y + i * step,
				area.width - step * (count - 1), area.height - step * (count - 1)));
			return bounds;
		}
		int[] fitted = fittingDesktopGrid(arrangement, count, area, normal, grid);
		if (fitted == null) fitted = fittingDesktopGrid(arrangement, count, area, compact, grid);
		if (fitted == null) return java.util.List.of();
		int rows = fitted[0], columns = fitted[1];
		var bounds = new ArrayList<Rectangle>(count);
		for (int i = 0; i < count; i++) {
			int row = i / columns, column = i % columns;
			// Adjacent cells use the same partition edges, including remainder pixels.
			int left = (int) ((long) area.width * column / columns);
			int right = (int) ((long) area.width * (column + 1) / columns);
			int top = (int) ((long) area.height * row / rows);
			int bottom = (int) ((long) area.height * (row + 1) / rows);
			bounds.add(new Rectangle(area.x + left, area.y + top, right - left, bottom - top));
		}
		return bounds;
	}

	private static int[] fittingDesktopGrid(WindowArrangement arrangement, int count, Rectangle area,
			Dimension minimum, int[] preferred) {
		if (desktopGridFits(preferred, area, minimum)) return preferred;
		// Explicit horizontal/vertical requests retain their orientation; only TILE
		// may choose a different grid to preserve ordinary minimum dimensions.
		if (arrangement != WindowArrangement.TILE) return null;
		int[] best = null;
		for (int columns = 1; columns <= count; columns++) {
			int[] candidate = { (count - 1) / columns + 1, columns };
			if (desktopGridFits(candidate, area, minimum) && (best == null
					|| Math.abs(candidate[0] - candidate[1]) < Math.abs(best[0] - best[1]))) best = candidate;
		}
		return best;
	}

	private static boolean desktopGridFits(int[] grid, Rectangle area, Dimension minimum) {
		return area.width / grid[1] >= minimum.width && area.height / grid[0] >= minimum.height;
	}

	private static void flushWindowRepaints(java.util.List<Window> windows) {
		javax.swing.JRootPane rootPane = windows.stream()
			.filter(javax.swing.RootPaneContainer.class::isInstance)
			.map(javax.swing.RootPaneContainer.class::cast)
			.map(javax.swing.RootPaneContainer::getRootPane)
			.findFirst().orElse(null);
		if (rootPane == null) return;
		javax.swing.RepaintManager repaintManager = javax.swing.RepaintManager.currentManager(rootPane);
		boolean doubleBufferingEnabled = repaintManager.isDoubleBufferingEnabled();
		try {
			// On Windows at 150% UI scale, top-level resize can leave the buffered
			// client surface blank even though the Swing component tree is laid out.
			// Paint the dirty regions synchronously without the offscreen buffer so
			// the resized windows have pixels before the desktop is captured/switched.
			repaintManager.setDoubleBufferingEnabled(false);
			for (Window window : windows) {
				window.validate();
				if (window instanceof javax.swing.RootPaneContainer rootPaneContainer) {
					rootPaneContainer.getContentPane().revalidate();
					rootPaneContainer.getContentPane().repaint();
				}
				window.repaint();
			}
			repaintManager.paintDirtyRegions();
		} finally {
			repaintManager.setDoubleBufferingEnabled(doubleBufferingEnabled);
		}
	}

	private void addArrangedFrames(int count) {
		for (int index = 0; index < count; index++) {
			NamedFrame frame = (NamedFrame) getProjectComboBox().getItemAt(index);
			frame.setActive(frame == previous);
			frame.setVisible(true);
			arrangedFrames.add(frame);
		}
	}

	private final class CascadePanel extends JPanel {
		private static final long serialVersionUID = 1L;
		CascadePanel() { setLayout(null); }
		@Override
		public void doLayout() {
			int offset = Math.max(24, Math.min(48, Math.min(getWidth(), getHeight()) / 12));
			int width = Math.max(1, getWidth() - offset * Math.max(0, getComponentCount() - 1));
			int height = Math.max(1, getHeight() - offset * Math.max(0, getComponentCount() - 1));
			for (int index = 0; index < getComponentCount(); index++)
				getComponent(index).setBounds(index * offset, index * offset, width, height);
		}
	}

	private void leaveArrangeAll() {
		if (arrangedFrames == null || container == null)
			return;
		container.remove(arrangedFrames);
		// Removing a component from a Swing container does not reset its visible
		// flag.  Clear it before returning to the single active-project view so
		// that the inactive project is neither painted nor reported as visible.
		for (Component component : arrangedFrames.getComponents())
			component.setVisible(false);
		arrangedFrames.removeAll();
		arrangedFrames = null;
	}

	private void refreshContainer() {
		if (container instanceof JComponent component)
			component.revalidate();
		else if (container != null) {
			container.invalidate();
			container.validate();
		}
		if (container != null)
			container.repaint();
		if (projectComboBox != null)
			projectComboBox.setToolTipText(describeWindowTooltip((NamedFrame) projectComboBox.getSelectedItem()));
	}
	public NamedFrame getFrame(String id) {
		for (int i = 0; i < getProjectComboBox().getItemCount(); i++) {
			NamedFrame frame = (NamedFrame)getProjectComboBox().getItemAt(i);
			if (frame.getId().equals(id))
				return frame;
		}
		return null;
	}
	public void addFrame(NamedFrame frame) {
		addFrame(frame, true);
	}

	@Override public void addFrame(NamedFrame frame, boolean activate) {
		boolean wasChanging = changingProjectSelection;
		changingProjectSelection = true;
		try { getProjectComboBox().addItem(frame); }
		finally { changingProjectSelection = wasChanging; }
		frame.setManager(this);
		if (primaryFrame == null) {
			primaryFrame = frame;
			if (frame instanceof DocumentFrame documentFrame) {
				Window window = container instanceof Window containerWindow
					? containerWindow : javax.swing.SwingUtilities.getWindowAncestor(container);
				if (window != null)
					installPrimaryWindowActivation(window);
			}
		}
		if (usesIndependentWindows() && frame instanceof DocumentFrame
				&& getProjectComboBox().getItemCount() > 1)
			createDocumentWindow(frame, activate);
		if (activate) activateFrame(frame);
		else setProjectComboSelection(previous);
		projectComboPanel.setVisible(true);

	}

	private boolean usesIndependentWindows() {
		return !GraphicsEnvironment.isHeadless()
				&& (container instanceof MainRibbonFrame
						|| javax.swing.SwingUtilities.getWindowAncestor(container) instanceof MainRibbonFrame);
	}

	private void createDocumentWindow(NamedFrame frame, boolean show) {
		MainRibbonFrame window = new MainRibbonFrame(describeWindow(frame), null);
		window.setGraphicManager(graphicManager);
		window.setWindowCloseAction(() -> graphicManager.closeDocumentWindow((DocumentFrame) frame));
		MicroProjectShell.installRibbonShell(window, graphicManager.getMenuManager(), graphicManager::showHelpDialog);
		graphicManager.installDocumentShortcuts(window);
		window.setSize(900, 650);
		window.setLocationByPlatform(true);
		window.getContentPane().add(frame, java.awt.BorderLayout.CENTER);
		documentWindowFocusListeners.put(window, installDocumentWindowActivation(window, (DocumentFrame)frame));
		// Register before showing the window.  FlatLaf can deliver the initial
		// focus event synchronously/asynchronously during setVisible(); without
		// this ordering activateFrame() treats the secondary document as a
		// primary child and briefly installs it in the wrong container.
		documentWindows.put(frame, window);
		if (show) window.setVisible(true);
	}

	private WindowFocusListener installDocumentWindowActivation(Window window, DocumentFrame frame) {
		WindowFocusListener listener = new WindowAdapter() {
			@Override public void windowGainedFocus(WindowEvent event) {
				GraphicManager manager = graphicManager;
				if (manager != null && canActivateDocumentWindow(frame)) manager.activateDocumentWindow(frame);
			}
		};
		window.addWindowFocusListener(listener);
		return listener;
	}

	private void installPrimaryWindowActivation(Window window) {
		if (primaryWindow == window && primaryWindowFocusListener != null)
			return;
		uninstallPrimaryWindowActivation();
		primaryWindow = window;
		if (window instanceof MainRibbonFrame mainWindow) {
			mainWindow.setWindowCloseAction(() -> {
				NamedFrame closingFrame = primaryFrame;
				GraphicManager manager = graphicManager;
				if (manager == null)
					return;
				if (closingFrame instanceof DocumentFrame documentFrame && !documentWindows.isEmpty())
					manager.closeDocumentWindow(documentFrame);
				else
					manager.closeApplication();
			});
		}
		primaryWindowFocusListener = new WindowAdapter() {
			@Override public void windowGainedFocus(WindowEvent event) {
				NamedFrame frame = primaryFrame;
				GraphicManager manager = graphicManager;
				if (frame instanceof DocumentFrame documentFrame && manager != null
						&& canActivateDocumentWindow(documentFrame))
					manager.activateDocumentWindow(documentFrame);
			}
		};
		primaryWindow.addWindowFocusListener(primaryWindowFocusListener);
	}

	private void uninstallPrimaryWindowActivation() {
		if (primaryWindow instanceof MainRibbonFrame mainWindow)
			mainWindow.setWindowCloseAction(null);
		if (primaryWindow != null && primaryWindowFocusListener != null)
			primaryWindow.removeWindowFocusListener(primaryWindowFocusListener);
		primaryWindow = null;
		primaryWindowFocusListener = null;
	}

	private void uninstallDocumentWindowActivation(Window window) {
		WindowFocusListener listener = documentWindowFocusListeners.remove(window);
		if (listener != null)
			window.removeWindowFocusListener(listener);
	}

	boolean canActivateDocumentWindow(DocumentFrame frame) {
		return graphicManager != null && isActive() && frame != null && frame.getProject() != null
				&& getAllFrames().contains(frame) && !graphicManager.isSettlingWindows();
	}

	private void promoteSecondaryWindowIfNeeded(NamedFrame removedFrame) {
		if (documentWindows.containsKey(removedFrame) || documentWindows.isEmpty())
			return;
		Map.Entry<NamedFrame, JFrame> replacement = documentWindows.entrySet().iterator().next();
		JFrame replacementWindow = replacement.getValue();
		replacementWindow.getContentPane().remove(replacement.getKey());
		documentWindows.remove(replacement.getKey());
		uninstallDocumentWindowActivation(replacementWindow);
		replacementWindow.dispose();
		primaryFrame = replacement.getKey();
	}

	private void updateDesktopWindowTitles() {
		Window primaryWindow = container instanceof Window ? (Window) container
				: javax.swing.SwingUtilities.getWindowAncestor(container);
		if (primaryWindow instanceof JFrame && primaryFrame != null)
			((JFrame) primaryWindow).setTitle(describeWindow(primaryFrame));
		for (Map.Entry<NamedFrame, JFrame> entry : documentWindows.entrySet())
			entry.getValue().setTitle(describeWindow(entry.getKey()));
	}

	public AbstractList<NamedFrame> getAllFrames() {
		JComboBox<Object> frames = getProjectComboBox();
		ArrayList<NamedFrame> list = new ArrayList<>(frames.getItemCount());
		for (int i = 0; i < frames.getItemCount(); i++) {
			NamedFrame frame = (NamedFrame)frames.getItemAt(i);
			list.add(frame);
		}
		return list;
	}


	public Component getSelectedFrame() {
		return (Component) getProjectComboBox().getSelectedItem();
	}

	@Override
	public NamedFrame getActiveFrame() {
		return previous;
	}

	public void removeFrame(NamedFrame frame) {
		if (frame == null) // in case of subproject for example, it didn't have its own frame
			return;
		leaveArrangeAll();
		boolean wasPrevious = previous == frame;
		promoteSecondaryWindowIfNeeded(frame);
		boolean wasChanging = changingProjectSelection;
		changingProjectSelection = true;
		try { getProjectComboBox().removeItem(frame); }
		finally { changingProjectSelection = wasChanging; }
		JFrame documentWindow = documentWindows.remove(frame);
		if (documentWindow != null) {
			uninstallDocumentWindowActivation(documentWindow);
			documentWindow.dispose();
		}
		else container.remove(frame);
		((DocumentFrame)frame).cleanUp();
		if (wasPrevious)
			previous = null;
		if (frame == primaryFrame && documentWindows.isEmpty()) {
			primaryFrame = null;
			uninstallPrimaryWindowActivation();
		}
		if (getProjectComboBox().getItemCount() == 0) {
			previous = null;
			container.add(emptyPanel,"Center");
			projectComboPanel.setVisible(false);

		} else {
			if (previous != null) {
				activateFrame(previous); // try to activate last activated
			} else {
				activateFrame((NamedFrame)getProjectComboBox().getItemAt(0)); // activate first one otherwise
			}
		}

	}


	public void showFrame(NamedFrame frame) {
		getProjectComboBox().setSelectedItem(frame);
	}
	public void update() {
		FrameComboBoxModel model=(FrameComboBoxModel)getProjectComboBox().getModel();
		model.update();
		for (Map.Entry<NamedFrame, JFrame> entry : documentWindows.entrySet())
			entry.getValue().setTitle(describeWindow(entry.getKey()));
		updateDesktopWindowTitles();
	}

	public void setTabTitle(NamedFrame frame, String tabTitle) {
		JFrame documentWindow = documentWindows.get(frame);
		if (documentWindow != null)
			documentWindow.setTitle(describeWindow(frame));
		updateDesktopWindowTitles();
	}

	@Override
	public boolean setDocumentWindowTitle(DocumentFrame frame, String title) {
		JFrame documentWindow = documentWindows.get(frame);
		if (documentWindow != null) {
			documentWindow.setTitle(title);
			return true;
		}
		if (frame == primaryFrame) {
			Window primaryWindow = container instanceof Window window
				? window : javax.swing.SwingUtilities.getWindowAncestor(container);
			if (primaryWindow instanceof JFrame primaryFrameWindow) {
				primaryFrameWindow.setTitle(title);
				return true;
			}
		}
		return false;
	}
	public com.microproject.ui.frame.workspace.Workspace getWorkspace() {
		return new com.microproject.ui.frame.workspace.Workspace();
	}

	final Container getEmptyPanel() {
		return emptyPanel;
	}

	public void restoreWorkspace(WorkspaceSetting w, int context) {
		restoreWorkspace(w, context, ProjectFactory.getInstance()::openProject);
	}

	/** Restores the workspace, loading the documents that are not open with {@code open}. */
	public void restoreWorkspace(WorkspaceSetting w, int context,
			java.util.function.Function<LoadOptions, Project> open) {
		FrameWorkspace ws = (FrameWorkspace) w;
		workspace = ws;
		restoringWorkspace = true;
		try {
			DocumentFrame selected = restoreDocuments(ws, context, open);
			if (selected == null)
				getProjectComboBox().setSelectedIndex(-1);
			else
				getProjectComboBox().setSelectedItem(selected);
		} finally {
			restoringWorkspace = false;
		}
	}

	/** Returns the frame to select: the one that was selected, or else the first that could be restored. */
	private DocumentFrame restoreDocuments(FrameWorkspace ws, int context,
			java.util.function.Function<LoadOptions, Project> open) {
		DocumentFrame selected = null;
		DocumentFrame first = null;
		int index = 0;
		for (Object item : ws.list) {
			DocumentFrame.Workspace documentFrameWorkspace = (DocumentFrame.Workspace) item;
			long projectId = documentFrameWorkspace.getProjectId();
			ProjectFactory factory = ProjectFactory.getInstance();
			Project project = projectForFrame(projectId, factory::findFromId, open);
			if (project != null) { // a document that cannot be loaded is left out; the others are restored
				DocumentFrame documentFrame = graphicManager.addProjectFrame(project); // will add to combo
				documentFrame.restoreWorkspace(documentFrameWorkspace, context); // a little ugly, in that the worspace is used above to create the frame
				if (first == null)
					first = documentFrame;
				if (index == ws.getSelectedIndex())
					selected = documentFrame;
			}
			index++;
		}
		// The stored index counts the documents that failed, so it cannot select in the combo box.
		return selected != null ? selected : first;
	}

	static Project projectForFrame(long projectId, java.util.function.LongFunction<Project> find,
			java.util.function.Function<LoadOptions, Project> open) {
		return ProjectLoadWorkflow.restoreWorkspaceProject(projectId, find, open);
	}

	public WorkspaceSetting createWorkspace(int context) {
		FrameWorkspace ws = new FrameWorkspace();
		ws.list = new LinkedList<>();
		for (int i = 0; i < getProjectComboBox().getItemCount(); i++) {
			DocumentFrame frame = (DocumentFrame)getProjectComboBox().getItemAt(i);
			ws.list.add(frame.createWorkspace(context));
		}
		ws.selectedIndex = getProjectComboBox().getSelectedIndex();
		return ws;
	}

	public static class FrameWorkspace implements WorkspaceSetting { // named FrameWorkspace to avoid conflict
		private static final long serialVersionUID = -4029197146082617077L;
		LinkedList<WorkspaceSetting> list;
		int selectedIndex;
		public final LinkedList<WorkspaceSetting> getList() {
			return list;
		}
		public final void setList(LinkedList<WorkspaceSetting> list) {
			this.list = list;
		}
		public final int getSelectedIndex() {
			return selectedIndex;
		}
		public final void setSelectedIndex(int selectedIndex) {
			this.selectedIndex = selectedIndex;
		}
	}
	final GraphicManager getGraphicManager() {
		return graphicManager;
	}
	public JPanel getProjectComboPanel() {
		return projectComboPanel;
	}

	public WindowArrangement getCurrentArrangement() {
		return currentArrangement;
	}

	final int getIndependentWindowCount() {
		return documentWindows.size();
	}

	final JFrame getIndependentWindow(NamedFrame frame) {
		return documentWindows.get(frame);
	}

}
