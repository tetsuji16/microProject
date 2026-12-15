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
package com.microproject.ui.view.network;

import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.Serializable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.AbstractAction;
import javax.swing.JViewport;
import javax.swing.KeyStroke;

import com.microproject.ui.view.graph.Graph;
import com.microproject.ui.view.graph.GraphParams;
import com.microproject.ui.view.graph.LinkRouting;
import com.microproject.ui.view.network.layout.NetworkLayout;
import com.microproject.ui.view.network.layout.NetworkLayoutEvent;
import com.microproject.ui.view.network.layout.NetworkLayoutListener;
import com.microproject.ui.view.link_routing.DefaultNetworkLinkRouting;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.undo.UndoController;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;
import com.microproject.view.network.PertManualPositions;

/**
*
*/
public class Network extends Graph implements NetworkLayoutListener, NetworkParams, SavableToWorkspace{
	public static final String BOX_SELECTION_PROPERTY = "networkBoxSelection";
	private transient NetworkBoxSelection boxSelection;
	private static final Logger logger = Logger.getLogger(Network.class.getName());
	private static final long serialVersionUID = -7976852605189565105L;
	protected AffineTransform transform;
	protected int zoom;
	protected LinkRouting routing = new DefaultNetworkLinkRouting();

	public Network(Project project,String viewName) {
		this(new NetworkModel(project,viewName),project);
		transform=new AffineTransform();
	}
	protected Network(NetworkModel model, Project project) {
		super(model,project);
		setForeground(FlatUiSupport.tableForeground());
		if (supportsBoxSelection()) {
			setFocusable(true);
			bindNavigation(KeyEvent.VK_LEFT, NetworkBoxSelection.Direction.LEFT);
			bindNavigation(KeyEvent.VK_RIGHT, NetworkBoxSelection.Direction.RIGHT);
			bindNavigation(KeyEvent.VK_UP, NetworkBoxSelection.Direction.UP);
			bindNavigation(KeyEvent.VK_DOWN, NetworkBoxSelection.Direction.DOWN);
			bindManualMoveNavigation();
		}
	}

	/** The shared graph also hosts WBS/RBS, which keep their existing interaction. */
	protected boolean supportsBoxSelection() {
		return false;
	}



	public void updateSize(){
		Rectangle bounds=((NetworkModel)getModel()).getBounds();
		GraphicConfiguration config=GraphicConfiguration.getInstance();
		setPreferredSize(new Dimension(bounds.x+bounds.width+config.getPertXOffset(),bounds.y+bounds.height+config.getPertYOffset()));
	}

	public void layoutChanged(NetworkLayoutEvent e){
		if (boxSelection != null && !boxSelection.ids().isEmpty() && boxSelection.retain(visibleBoxes().keySet())) selectionChanged();
		updateSize();
		revalidate();
		repaint();
	}

	private NetworkBoxSelection boxSelection() {
		if (boxSelection == null) boxSelection = new NetworkBoxSelection();
		return boxSelection;
	}

	/** Diagram selection remains independent of the transient drag/hover gesture. */
	public Set<Long> selectedBoxIds() {
		return boxSelection().ids();
	}

	boolean isBoxSelected(GraphicNode node) {
		Long id = boxId(node);
		return supportsBoxSelection() && id != null && boxSelection().contains(id);
	}

	void selectBox(GraphicNode node, boolean toggle) {
		if (!supportsBoxSelection() || !isEnabled()) return;
		Long id = boxId(node);
		if (toggle ? boxSelection().toggle(id) : boxSelection().select(id)) selectionChanged();
	}

	private void selectionChanged() {
		repaint();
		firePropertyChange(BOX_SELECTION_PROPERTY, null, selectedBoxIds());
	}

	private void bindNavigation(int key, NetworkBoxSelection.Direction direction) {
		bindNavigation(key, direction, false);
		bindNavigation(key, direction, true);
	}

	private void bindNavigation(int key, NetworkBoxSelection.Direction direction, boolean extend) {
		String action = "network.navigate." + direction + (extend ? ".extend" : "");
		getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, extend ? InputEvent.SHIFT_DOWN_MASK : 0), action);
		getActionMap().put(action, new AbstractAction() {
			@Override public void actionPerformed(ActionEvent event) {
				if (!isEnabled()) return;
				Map<Long, Rectangle2D> bounds = new LinkedHashMap<>();
				visibleBoxes().forEach((id, node) -> bounds.put(id, node.getPertShape().getBounds2D()));
				if (boxSelection().move(bounds, direction, extend)) {
					Long focused = boxSelection().focus();
					if (focused != null) scrollRectToVisible(scale(bounds.get(focused).getBounds()));
					selectionChanged();
				}
			}
		});
	}

	/** Binds Ctrl+arrow keys to move selected boxes in manual layout mode. */
	private void bindManualMoveNavigation() {
		int ctrlMask = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		bindManualMoveNavigation(KeyEvent.VK_LEFT, NetworkBoxSelection.Direction.LEFT, ctrlMask);
		bindManualMoveNavigation(KeyEvent.VK_RIGHT, NetworkBoxSelection.Direction.RIGHT, ctrlMask);
		bindManualMoveNavigation(KeyEvent.VK_UP, NetworkBoxSelection.Direction.UP, ctrlMask);
		bindManualMoveNavigation(KeyEvent.VK_DOWN, NetworkBoxSelection.Direction.DOWN, ctrlMask);
	}

	private void bindManualMoveNavigation(int key, NetworkBoxSelection.Direction direction, int modifiers) {
		String action = "network.move." + direction;
		getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, modifiers), action);
		getActionMap().put(action, new AbstractAction() {
			@Override public void actionPerformed(ActionEvent event) {
				if (!isEnabled()) return;
				if (!supportsBoxSelection()) return;
				if (!isManualLayoutEnabled()) return;
				Set<Long> selected = selectedBoxIds();
				if (selected.isEmpty()) return;
				if (getProject().isReadOnly() || getModel().isReadOnly()) return;

				// Check if any selected task is read-only
				for (Long id : selected) {
					GraphicNode node = visibleBoxes().get(id);
					if (node != null && node.getNode().getImpl() instanceof Task task && task.isReadOnly()) return;
				}

				moveSelectedBoxes(direction);
			}
		});
	}

	/** Returns whether manual layout mode is enabled. */
	private boolean isManualLayoutEnabled() {
		PertManualPositions pmp = getProject().findTransientDocumentState(PertManualPositions.class);
		return pmp != null && pmp.isManualLayoutEnabled();
	}

	/** Moves all selected boxes by one grid cell in the given direction. */
	private void moveSelectedBoxes(NetworkBoxSelection.Direction direction) {
		GraphicConfiguration config = GraphicConfiguration.getInstance();
		double cellWidth = config.getPertCellWidth();
		double cellHeight = config.getPertCellHeight();
		double dx = 0, dy = 0;
		switch (direction) {
			case LEFT -> dx = -cellWidth;
			case RIGHT -> dx = cellWidth;
			case UP -> dy = -cellHeight;
			case DOWN -> dy = cellHeight;
		}
		if (dx == 0 && dy == 0) return;

		PertManualPositions pmp = getProject().getOrCreateTransientDocumentState(PertManualPositions.class, PertManualPositions::new);
		Map<Long, PertManualPositions.Position> previous = new LinkedHashMap<>();
		Map<Long, PertManualPositions.Position> next = new LinkedHashMap<>();

		for (Long id : selectedBoxIds()) {
			PertManualPositions.Position currentPos = pmp.getPosition(id);
			if (currentPos == null) {
				// No manual position yet - use the current layout position as base
				GraphicNode node = visibleBoxes().get(id);
				if (node != null && node.getPertCenter() != null) {
					Point2D layoutCenter = node.getPertCenter();
					// Auto layout uses stored Y as shape top, unlike manual override
					GraphicConfiguration gc = GraphicConfiguration.getInstance();
					double halfBoxHeight = gc.getPertCellHeight() / 2.0;
					currentPos = new PertManualPositions.Position(layoutCenter.getX(), layoutCenter.getY() + halfBoxHeight);
				} else {
					continue;
				}
			}
			previous.put(id, currentPos);
			next.put(id, new PertManualPositions.Position(currentPos.x() + dx, currentPos.y() + dy));
		}

		if (next.isEmpty()) return;

		UndoController undoController = getProject().getUndoController();
		if (undoController != null && undoController.getEditSupport() != null) {
			undoController.getEditSupport().postEdit(new NetworkBoxMoveMultiEdit(this, previous, next, this));
		}
		pmp.setPositions(next);
		getProject().setDirty(true);
		relayout();
		selectionChanged();
	}

	private Map<Long, GraphicNode> visibleBoxes() {
		Map<Long, GraphicNode> boxes = new LinkedHashMap<>();
		if (getCache() == null) return boxes;
		for (var nodes = getModel().getNodeIterator(); nodes.hasNext();) {
			GraphicNode node = nodes.next();
			Long id = boxId(node);
			if (id != null && node.getPertShape() != null && !node.getPertShape().getBounds2D().isEmpty()) boxes.put(id, node);
		}
		return boxes;
	}

	private static Long boxId(GraphicNode node) {
		return node != null && node.getNode().getImpl() instanceof Task task ? task.getUniqueId() : null;
	}

	public boolean canAlignSelectedBoxes() {
		return alignmentTargets().size() >= 2;
	}

	private Map<Long, NetworkBoxAlignment.Box> alignmentTargets() {
		Set<Long> selected = selectedBoxIds();
		if (!supportsBoxSelection() || selected.size() < 2 || !isEnabled() || getCache() == null || getProject().isReadOnly() || getNetworkLayout() == null
				|| getModel().isReadOnly()) return Map.of();
		UndoController undo = getProject().getUndoController();
		if (undo == null || undo.getEditSupport() == null) return Map.of();
		Map<Long, GraphicNode> visible = visibleBoxes();
		Map<Long, NetworkBoxAlignment.Box> targets = new LinkedHashMap<>();
		GraphicConfiguration config = GraphicConfiguration.getInstance();
		double halfBoxHeight = displayOptions.boxSize(config.getPertCellWidth(), config.getPertCellHeight()).height / 2.0;
		Map<Long, PertManualPositions.Position> existing = getManualPositions();
		for (long id : selected) {
			GraphicNode node = visible.get(id);
			if (node == null || !(node.getNode().getImpl() instanceof Task task) || task.isReadOnly()
					|| task.getOwningProject() != getProject() || node.getPertCenter() == null) return Map.of();
			Point2D layoutCenter = node.getPertCenter();
			// Auto layout uses its stored Y as the shape top, unlike a manual override.
			var manualCenter = existing.get(id);
			if (manualCenter == null) manualCenter = new PertManualPositions.Position(
				layoutCenter.getX(), layoutCenter.getY() + halfBoxHeight);
			targets.put(id, new NetworkBoxAlignment.Box(node.getPertShape().getBounds2D(), manualCenter));
		}
		return targets;
	}

	/** One view-state edit for the whole selection; no schedule data is changed. */
	public boolean alignSelectedBoxes(NetworkBoxAlignment alignment) {
		Map<Long, PertManualPositions.Position> next = alignment.plan(alignmentTargets());
		if (next.isEmpty()) return false;
		Map<Long, PertManualPositions.Position> previous = new LinkedHashMap<>();
		Map<Long, PertManualPositions.Position> existing = getManualPositions();
		next.keySet().forEach(id -> previous.put(id, existing.get(id)));
		Project project = getProject();
		NetworkBoxPlacement.apply(project, next);
		project.getUndoController().getEditSupport().postEdit(new NetworkBoxAlignmentEdit(project, previous, next));
		return true;
	}

	@Override
	public void setCache(NodeModelCache cache) {
		super.setCache(cache);
		if (!supportsBoxSelection()) return;
		if (cache != null) NetworkBoxPlacement.of(getProject()).attach(this);
		else detachBoxPlacement();
	}

	@Override
	public void cleanUp() {
		detachBoxPlacement();
		super.cleanUp();
	}

	private void detachBoxPlacement() {
		if (!supportsBoxSelection()) return;
		NetworkBoxPlacement placement = getProject().findTransientDocumentState(NetworkBoxPlacement.class);
		if (placement != null) placement.detach(this);
	}

	public void zoomIn(){
		if (zoom==barStyles.getMaxZoom()) return;
		((NetworkUI)ui).resetForms();
		transform.concatenate(AffineTransform.getScaleInstance(barStyles.getRatioX(zoom,true),barStyles.getRatioY(zoom++,true)));
		((NetworkModel)getModel()).updateCellBounds();
	}
	public void zoomOut(){
		if (zoom==barStyles.getMinZoom()) return;
		((NetworkUI)ui).resetForms();
		transform.concatenate(AffineTransform.getScaleInstance(barStyles.getRatioX(zoom,false),barStyles.getRatioY(zoom--,false)));
		((NetworkModel)getModel()).updateCellBounds();
	}
	public boolean canZoomIn() {
		return zoom!=barStyles.getMaxZoom();
	}
	public boolean canZoomOut() {
		return zoom!=barStyles.getMinZoom();
	}
	public AffineTransform getTransform() {
				return transform;
			}
			public int getZoom() {
				return zoom;
			}
			@Override
			public Map<Long, PertManualPositions.Position> getManualPositions() {
				PertManualPositions pmp = getProject().findTransientDocumentState(PertManualPositions.class);
				return pmp != null ? pmp.getPositions() : Collections.emptyMap();
			}

		@Override
				public WorkspaceSetting createWorkspace(int context) {
					Workspace ws = new Workspace();
					ws.zoom = zoom;
					ws.progressMarks = Boolean.valueOf(displayOptions.isProgressMarks());
					ws.linkLabels = Boolean.valueOf(displayOptions.isLinkLabels());
					ws.straightLinks = Boolean.valueOf(displayOptions.isStraightLinks());
					ws.collapsedBoxes = Boolean.valueOf(displayOptions.isCollapsed());
					ws.boxSpacing = Integer.valueOf(displayOptions.getBoxSpacing());
					ws.boxStyles = displayOptions.encodeStyles();
			Container p = getParent();
			if (p instanceof JViewport) {
				ws.viewPosition = ((JViewport)p).getViewPosition();
			}
			return ws;
			}
	public LinkRouting getRouting(){
		return routing;
	}
	private final NetworkDisplayOptions displayOptions = new NetworkDisplayOptions();
	@Override public NetworkDisplayOptions getDisplayOptions() {
		return displayOptions;
	}
	/** Switches the link routing between orthogonal and straight lines, keeping the diagram orientation. */
	public void setStraightLinks(boolean straight) {
		displayOptions.setStraightLinks(straight);
		boolean vertical = !(routing instanceof com.microproject.ui.view.link_routing.NetworkLinkRouting nr) || nr.isVertical();
		com.microproject.ui.view.link_routing.NetworkLinkRouting next = straight
			? new com.microproject.ui.view.link_routing.StraightNetworkLinkRouting()
			: new DefaultNetworkLinkRouting();
		next.setVertical(vertical);
		this.routing = next;
		repaint();
	}
	/** Repaints after a display option changed that alters the box size or spacing. */
	public void relayout() {
		((NetworkUI)ui).resetForms();
		if (getNetworkLayout() != null) getNetworkLayout().updateBounds();
		repaint();
	}
	public void setRouting(LinkRouting routing) {
		this.routing=routing;
	}
	private void makeZoom(int newZoom) {
		int factor = newZoom - zoom;
		if (factor > 0) {
			for (int i =0; i < factor; i++)
				zoomIn();
		} else {
			for (int i =0; i > factor; i--)
				zoomOut();
		}
	}
	public boolean useTextures() {
		return true;
	}
	public void restoreWorkspace(WorkspaceSetting w, int context) {
			Workspace ws = (Workspace) w;
			makeZoom(ws.zoom);
			displayOptions.setProgressMarks(ws.progressMarks != null && ws.progressMarks.booleanValue());
			displayOptions.setLinkLabels(ws.linkLabels != null && ws.linkLabels.booleanValue());
			boolean wasCollapsed = displayOptions.isCollapsed();
			int wasSpacing = displayOptions.getBoxSpacing();
			displayOptions.setCollapsed(ws.collapsedBoxes != null && ws.collapsedBoxes.booleanValue());
			displayOptions.setBoxSpacing(ws.boxSpacing == null ? 0 : ws.boxSpacing.intValue());
			displayOptions.decodeStyles(ws.boxStyles);
			setStraightLinks(ws.straightLinks != null && ws.straightLinks.booleanValue());
			if (wasCollapsed != displayOptions.isCollapsed() || wasSpacing != displayOptions.getBoxSpacing()) relayout();
		Container p = getParent();
		if (p instanceof JViewport && ws.viewPosition != null) {
			try {
			((JViewport)p).setViewPosition(ws.viewPosition);
			} catch (RuntimeException e) {
				logger.log(Level.FINE, "problem restoring viewport to point {0}", ws.viewPosition);
			}
		}
	}
		public static class Workspace implements WorkspaceSetting, Serializable  {
				private static final long serialVersionUID = 7804032466144588065L;
				int zoom;
				Point viewPosition = null;
				Boolean progressMarks;
				Boolean linkLabels;
				Boolean straightLinks;
				Boolean collapsedBoxes;
				Integer boxSpacing;
				String boxStyles;
				public int getZoom() {
					return zoom;
				}

				public void setZoom(int zoom) {
					this.zoom = zoom;
				}

				public Point getViewPosition() {
					return viewPosition;
				}

				public void setViewPosition(Point viewPosition) {
					this.viewPosition = viewPosition;
				}
			}
	public Rectangle getPrintBounds() {
		return null;
	}
	public void setPrintBounds(Rectangle printBounds) {
	}
	public int getPrintCols() {
		return 0;
	}
	public int getPrintRows() {
		return 0;
	}
	public NetworkLayout getNetworkLayout() {
		return ((NetworkModel)getModel()).getNetworkLayout();
	}
	public boolean isLeftPartVisible() {
		return true;
	}
	public boolean isRightPartVisible() {
		return true;
	}
	public void setLeftPartVisible(boolean visible){}
	public void setRightPartVisible(boolean visible){}
	public boolean isSupportLeftAndRightParts(){return false;}
	public void setSupportLeftAndRightParts(boolean supports){}
	public GraphParams createSafePrintCopy() {return this;}


}

