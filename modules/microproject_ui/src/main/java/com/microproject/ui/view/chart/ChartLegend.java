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
package com.microproject.ui.view.chart;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListSelectionModel;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.ListCellRenderer;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.event.TreeSelectionListener;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeSelectionModel;
import javax.swing.tree.TreePath;


import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.CellConstraints;
import com.microproject.ui.layout.FormLayout;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.view.IconManager;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeListener;
import com.microproject.ui.view.swing.Util;
import com.microproject.ui.toolbar.TransformComboBox;
import com.microproject.ui.toolbar.TransformComboBoxModel;
import com.microproject.node.Node;
import com.microproject.node.NodeList;
import com.microproject.node.model.NodeModel;
import com.microproject.node.transform.CommonTransformFactory;
import com.microproject.model.assignment.HasAssignmentsImpl;
import com.microproject.model.assignment.HasTimeDistributedData;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.Project;
import com.microproject.i18n.Messages;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;

/**
 *
 */
@SuppressWarnings("deprecation")
public class ChartLegend  implements SelectionNodeListener, Serializable , SavableToWorkspace{
	private static final long serialVersionUID = 5098599798868391983L;

	JTree tree;

	JCheckBox selectedOnTop;
	JCheckBox cumulative;
	JCheckBox histogram;
	JRadioButton cost;
	JRadioButton work;
	JScrollPane treeScrollPane = null;
	JScrollPane tracesScrollPane = null;
	boolean selecting = false;
	JList<Object> workTraces;
	JList<Object> costTraces;
	
	boolean simple;
	ChartInfo chartInfo;
	List<Object> selectedObjects = new ArrayList<>();
	List<Resource> selectedResourcesFromTasks = new ArrayList<>();
	List<Resource> selectedResourcesOnTree = new ArrayList<>();
	TransformComboBox filterComboBox = null;
	JList<Object> tracesList;

	public ChartLegend(ChartInfo chartInfo) {
		super();
		this.chartInfo = chartInfo;
		this.simple = chartInfo.isResourceGraph();
	}
	
	/**
	 * Moves the resource shown by the Resource Graph one row up (-1) or down (+1) the resource list.
	 *
	 * @return false when the list is empty or already at that end
	 */
	boolean selectAdjacentResource(int delta) {
		if (tree == null)
			return false;
		int target = adjacentResourceRow(delta);
		if (target < 0)
			return false;
		tree.setSelectionRow(target);
		tree.scrollRowToVisible(target);
		return true;
	}

	/** Whether {@link #selectAdjacentResource} would move in that direction. */
	boolean hasAdjacentResource(int delta) {
		return tree != null && adjacentResourceRow(delta) >= 0;
	}

	/** The next row in that direction that is not blank, or -1 at the end of the list. */
	private int adjacentResourceRow(int delta) {
		int rows = tree.getRowCount();
		int[] selected = tree.getSelectionRows();
		int target = (selected == null || selected.length == 0 ? (delta > 0 ? -1 : rows) : selected[0]) + delta;
		while (target >= 0 && target < rows && isBlankRow(target))
			target += delta;
		return target >= 0 && target < rows ? target : -1;
	}

	private boolean isBlankRow(int row) {
		return tree.getPathForRow(row).getLastPathComponent() instanceof GraphicNode graphicNode
				&& graphicNode.getNode().isVoid();
	}

	void rebuildTree() {
		syncNamedFilter();
		initTree();
	}
	
	private void syncNamedFilter() {
		if (filterComboBox == null)
			return;
		String id = chartInfo.getFilterConfiguration().getTransform().getUserFilterId();
		for (int i = 0; i < filterComboBox.getItemCount(); i++) {
			if (filterComboBox.getItemAt(i) instanceof CommonTransformFactory option && option.getId().equals(id)) {
				if (!option.equals(filterComboBox.getSelectedItem()))
					filterComboBox.setSelectedItem(option);
				return;
			}
		}
	}

	private void initTree() {
		tree = new JTree(chartInfo.getCache());
		tree.setExpandsSelectedPaths(true);
		tree.getSelectionModel().setSelectionMode(simple
				? DefaultTreeSelectionModel.SINGLE_TREE_SELECTION
				: DefaultTreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
		final JTree finalTree = tree;
		tree.addTreeSelectionListener(new TreeSelectionListener() {
			public void valueChanged(TreeSelectionEvent evt) {
				if (!selecting) {
					TreePath[] paths = ((JTree)evt.getSource()).getSelectionPaths();
					chartInfo.updateChart(selectedObjects,pathsToList(paths));
				}
				chartInfo.fireResourceSelectionChanged();
			}
			
		});
		tree.setCellRenderer(new TreeRenderer());
		if (treeScrollPane == null)
			treeScrollPane = new JScrollPane(tree);
		else
			treeScrollPane.getViewport().add(tree);
	}
	
	JList<Object> getListInstance(boolean cost) {
		final JList<Object> list = new JList<>() { // do not want to update the UI. see below also
			private static final long serialVersionUID = 1L;
		};
		list.setSelectionMode(DefaultListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		list.setCellRenderer( new ListRenderer());
		setListFields(list,cost);
		if (!simple) {
			if (cost)
				list.setSelectedIndex(0);
			else
				list.setSelectedIndices(new int[] { 0, 1, 2 }); // Work, Actual Work, Remaining Work
			list.addListSelectionListener(new ListSelectionListener() {
				public void valueChanged(ListSelectionEvent e) {
					if (chartInfo.isRestoring()) // don't want to listen if updating from workspace
						return;
				    if (e.getValueIsAdjusting() == false) {
				    	chartInfo.setTraces(list.getSelectedValues());
				    }
				}
			});
		}
			
		return list;
	}
	
	public void setControlValues() {
		if (simple) {
			selectedOnTop.setSelected(chartInfo.isSelectedOnTop()); // start off as histogram
		} else {
			cumulative.setSelected(chartInfo.isCumulative()); // start off as histogram
			histogram.setSelected(chartInfo.isHistogram()); // start off as histogram
			work.setSelected(chartInfo.isWork());
			cost.setSelected(!chartInfo.isWork());
			Util.setSelectedValues(tracesList,chartInfo.traces);
		}
		
	}
	void initControls() {
		chartInfo.setAxisPanel(new AxisPanel(chartInfo));
		filterComboBox=new TransformComboBox(null,MenuActionConstants.ACTION_CHOOSE_FILTER,TransformComboBoxModel.FILTER);
		filterComboBox.setView(chartInfo.getFilterConfiguration());
		filterComboBox.addActionListener(new ActionListener() {

			public void actionPerformed(ActionEvent e) {
				if (chartInfo.isRestoring())
					return;
		        TransformComboBox combo = (TransformComboBox) e.getSource();
				CommonTransformFactory factory = (CommonTransformFactory)combo.getSelectedItem();
				TransformComboBoxModel model = (TransformComboBoxModel) combo.getModel();
				if (factory != null && !factory.getId().equals(model.getView().getTransform().getUserFilterId()))
					model.changeTransform(factory);
			}});
		
		initTree();
		Object[] fields = getFields(false);
		
		workTraces = getListInstance(false);
		tracesList = workTraces; // start off work
		tracesScrollPane = new JScrollPane(workTraces);

		if (simple) {
			chartInfo.setTraces(fields);
			tree.getSelectionModel().setSelectionMode(DefaultTreeSelectionModel.SINGLE_TREE_SELECTION); // allow only 1 for histogram
			
			selectedOnTop = new JCheckBox(Messages.getString("Text.ShowSelectedOnTop")); //$NON-NLS-1$
			selectedOnTop.addItemListener(new ItemListener() {
				public void itemStateChanged(ItemEvent e) {

					chartInfo.setSelectedOnTop(e.getStateChange() == ItemEvent.SELECTED);
					Object[] traces = getFields(false);
			    	chartInfo.setTraces(traces);
					refreshResourceGraphEntries();
				}
			});
			selectedOnTop.setSelected(chartInfo.isSelectedOnTop()); // start off as histogram
			
			return;
		}

		workTraces.setVisibleRowCount(HasTimeDistributedData.tracesCount);
		costTraces = getListInstance(true);		
		cumulative = new JCheckBox(Messages.getString("Text.Cumulative")); //$NON-NLS-1$
		cumulative.setSelected(chartInfo.isCumulative()); // start off as histogram
		cumulative.addItemListener(new ItemListener() {
			public void itemStateChanged(ItemEvent e) {
				chartInfo.setCumulative(e.getStateChange() == ItemEvent.SELECTED);
			}
		});
		histogram = new JCheckBox(Messages.getString("Text.Histogram")); //$NON-NLS-1$
		histogram.setSelected(chartInfo.isHistogram()); // start off as histogram
		histogram.addItemListener(new ItemListener() {
			public void itemStateChanged(ItemEvent e) {
				boolean histogramSelected = e.getStateChange() == ItemEvent.SELECTED;
				chartInfo.setHistogram(histogramSelected);
				if (histogramSelected) {
					workTraces.setSelectionMode(DefaultListSelectionModel.SINGLE_SELECTION); // allow only 1 for histogram
					costTraces.setSelectionMode(DefaultListSelectionModel.SINGLE_SELECTION); // allow only 1 for histogram
				} else {
					workTraces.setSelectionMode(DefaultListSelectionModel.MULTIPLE_INTERVAL_SELECTION); // allow many
					costTraces.setSelectionMode(DefaultListSelectionModel.MULTIPLE_INTERVAL_SELECTION); // allow only 1 for histogram					
				}
			}
		});

		work = new JRadioButton(Messages.getString("Text.work")); //$NON-NLS-1$
		work.setSelected(chartInfo.isWork());
		cost = new JRadioButton(Messages.getString("Text.cost")); //$NON-NLS-1$


		ItemListener costWork = new ItemListener() {
			public void itemStateChanged(ItemEvent e) {
				boolean isCost = e.getSource() == cost;
				chartInfo.setWork(!isCost);
				tracesList = isCost ? costTraces : workTraces;
				tracesScrollPane.getViewport().add(tracesList);
				if (!chartInfo.isRestoring())
					chartInfo.setTraces(tracesList.getSelectedValues());
			}
		}; 
		cost.addItemListener(costWork);
		work.addItemListener(costWork);
		ButtonGroup group = new ButtonGroup();
		group.add(cost);
		group.add(work);

		// The initial list selection predates the listener. Publish it just like a user edit.
		chartInfo.setTraces(workTraces.getSelectedValuesList().toArray());
	}


	
	private class TreeRenderer extends DefaultTreeCellRenderer {
		private static final long serialVersionUID = 1L;
		private final Icon activeIcon = IconManager.getIcon("greenCircle"); //$NON-NLS-1$
		private final Icon emptyIcon = activeIcon == null ? null : new EmptyMarker(activeIcon);

		@Override
		public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected,
				boolean expanded, boolean leaf, int row, boolean hasFocus) {
			super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
			if (value instanceof GraphicNode node && node.getNode().getImpl() instanceof Resource resource)
				setIcon(selectedResourcesFromTasks.contains(resource) ? activeIcon : emptyIcon);
			return this;
		}
	}

	// JTree caches a row's size before the task selection changes. Keep the marker slot even when it is empty.
	private record EmptyMarker(Icon marker) implements Icon {
		@Override public int getIconWidth() { return marker.getIconWidth(); }
		@Override public int getIconHeight() { return marker.getIconHeight(); }
		@Override public void paintIcon(Component c, Graphics g, int x, int y) { }
	}

	class ListRenderer extends JLabel implements ListCellRenderer<Object> {
		private static final long serialVersionUID = 1L;
	   public ListRenderer () {
	       // Don't paint behind the component
	       setOpaque(true);
	   }

	   public Component getListCellRendererComponent(JList<?> list,
	         Object value, // value to display
	         int index,    // cell index
	         boolean iss,  // is selected
	         boolean chf) { // cell has focus?
			setText(legendText(value));
			setBackground(list.getBackground());
			setForeground(ThemeColor.of(FlatUiSupport::labelForeground));
			ResourceGraphSettings settings = chartInfo.getResourceGraphSettings();
			setIcon(chartInfo.isResourceGraph()
				? new LegendSwatch(settings.getDisplayColor(value), settings.isLine(value), settings.isDashed(value), true)
				: new LegendSwatch(ChartHelper.getColorForField(value), HasTimeDistributedData.AVAILABILITY.equals(value), false, iss));
			setIconTextGap(6);
			Border focus = chf ? UIManager.getBorder("List.focusCellHighlightBorder") : null; //$NON-NLS-1$
			setBorder(focus != null ? focus : BorderFactory.createEmptyBorder(1, 4, 1, 4));
			return this;
	   }
	}

	/** The overallocation of one resource is marked with the name the legend uses for that resource's own work. */
	private static String legendText(Object entry) {
		if (entry == ResourceGraphSettings.Item.OVERALLOCATED_FILTERED)
			return com.microproject.model.assignment.TimeDistributedConstants.label(HasTimeDistributedData.OVERALLOCATED);
		if (entry == ResourceGraphSettings.Item.OVERALLOCATED_RESOURCE)
			return com.microproject.model.assignment.TimeDistributedConstants.label(HasTimeDistributedData.OVERALLOCATED)
				+ " (" + com.microproject.model.assignment.TimeDistributedConstants.label(HasTimeDistributedData.SELECTED) + ")"; //$NON-NLS-1$ //$NON-NLS-2$
		return com.microproject.model.assignment.TimeDistributedConstants.label(entry);
	}

	/** Lists what the resource graph draws with its current settings; the traces of the chart stay as they are. */
	void refreshResourceGraphEntries() {
		if (workTraces == null)
			return;
		setListFields(workTraces, false);
		tracesScrollPane.revalidate();
		tracesScrollPane.repaint();
	}

	/** Sample of a series: a filled box or a solid or dashed line while the series is shown, an empty box while it is hidden. */
	record LegendSwatch(Color color, boolean line, boolean dashed, boolean shown) implements Icon {
		@Override
		public int getIconWidth() {
			return 14;
		}

		@Override
		public int getIconHeight() {
			return 12;
		}

		@Override
		public void paintIcon(Component component, Graphics g, int x, int y) {
			if (!shown) {
				g.setColor(FlatUiSupport.disabledForeground());
				g.drawRect(x, y, getIconWidth() - 1, getIconHeight() - 1);
				return;
			}
			g.setColor(color);
			if (dashed) {
				g.fillRect(x, y + getIconHeight() / 2 - 1, 6, 3);
				g.fillRect(x + getIconWidth() - 6, y + getIconHeight() / 2 - 1, 6, 3);
			} else if (line)
				g.fillRect(x, y + getIconHeight() / 2 - 1, getIconWidth(), 3);
			else
				g.fillRect(x, y, getIconWidth(), getIconHeight());
		}
	}

	
	/** The resources of the selected rows; the list also shows blank rows, which stand for no resource. */
	private List<Resource> pathsToList(TreePath[] paths) {
		List<Resource> list = new ArrayList<>(paths == null ? 0 : paths.length);
		if (paths != null) {
			for (int i=0; i < paths.length; i++) {
				if (paths[i].getLastPathComponent() instanceof GraphicNode graphicNode
						&& graphicNode.getNode().getImpl() instanceof Resource resource)
					list.add(resource);
			}
		}
		return list;
	}
	
	
	public JComponent createContentPanel() {
		// Separating the component initialization and configuration
		// from the layout code makes both parts easier to read.
		initControls();
		FormLayout layout = new FormLayout("p:grow, 3dlu,100dlu:grow,5dlu, default, 5dlu", // cols //$NON-NLS-1$
				"p, 3dlu, p, 3dlu, p, 3dlu, " + (simple ? "" : "fill:") + "p:grow, 5dlu"); // rows		 //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$

		// Create a builder that assists in adding components to the container.
		// Wrap the panel with a standardized border.
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setBorder(BorderFactory.createEmptyBorder(0, 5 ,0 ,0)); 
		CellConstraints cc = new CellConstraints();
		
		builder.addLabel(Messages.getString("ChartLegend.ResourceFilter"),		cc.xy  (1,1)); //$NON-NLS-1$
		builder.add(filterComboBox,		cc.xy  (3,1));
		builder.add(treeScrollPane,	cc.xywh(1,3,3,5));
		builder.add(tracesScrollPane		,cc.xy  (5,7));
		if (simple){
			builder.add(selectedOnTop,				cc.xy  (5,1));
		}else{
			builder.add(cumulative,				cc.xy  (5,1));
			builder.add(histogram,				cc.xy  (5,3));		
			builder.add(workCostRadioPanel(),			cc.xy  (5,5));
		}
		return builder.getPanel();
	}
	
	public Component workCostRadioPanel() {
		JPanel panel = new JPanel();
		panel.add(work);
		panel.add(cost);
		return panel;
	}
 	private Object[] getFields(boolean cost) {
 		if (simple) {
			return chartInfo.isSelectedOnTop() ? HasTimeDistributedData.histogramTypes : HasTimeDistributedData.reverseHistogramTypes;
 		}
 		return cost ? HasTimeDistributedData.costTypes : HasTimeDistributedData.workTypes;
 	}
	
	private void setListFields(JList<Object> list, boolean cost) {
		Object[] items = simple ? chartInfo.getResourceGraphSettings().legendEntries(getFields(cost)) : getFields(cost);
		list.setListData(items);
		list.setVisibleRowCount(items.length);
		if (simple) {
			list.setEnabled(false); // in simple mode, no selection allowed
		}
	}

	private List<Object> getListFromNodeList(List<? extends Node> nodes) {
		List<Object> implList = NodeList.nodeListToImplList(nodes);
		// normally it is tasks or resources, but if project, make sure its works too
		if (implList.isEmpty() || !(implList.get(0) instanceof Project)) 
			return implList;
	
		long taskCount = 0;
		for (Object item : implList) {
			taskCount = Math.min(Integer.MAX_VALUE, taskCount + ((Project) item).getTaskList().size());
		}
		final List<Object> resultList = new ArrayList<>((int) taskCount);
		for (Object item : implList) {
			((Project)item).forTasks(resultList::add);
		}
		return resultList;
	}
	public void selectionChanged(SelectionNodeEvent e) {
		
		if (!chartInfo.isVisible())
			return;
		
		List<? extends Node> nodes = e.getNodes();
		selectedObjects = getListFromNodeList(nodes);
		List<Resource> resList = extractResources(selectedObjects);
		if (resList.isEmpty())
			selectedResourcesFromTasks = extractResources(HasAssignmentsImpl.extractOppositeList(selectedObjects,false));
		else {
			selectedResourcesFromTasks = resList; // top view is resource list
			selectedObjects = null;
		}
		setTreeSelection(selectedResourcesFromTasks);
		chartInfo.updateChart(selectedObjects,selectedResourcesOnTree);
	}
	
	private List<Resource> extractResources(List<?> list) {
		ArrayList<Resource> resList = new ArrayList<>(list.size());
		for (Object obj : list) {
			if (obj instanceof Resource)
				resList.add((Resource) obj);
		}
		return resList;
	}
	private void setTreeSelection(List<Resource> resources) {
		selecting = true;
		selectedResourcesOnTree.clear();
		selectedResourcesOnTree.addAll(resources);
		selectedResourcesOnTree.remove(ResourceImpl.getUnassignedInstance());
		int[] sel = new int[selectedResourcesOnTree.size()]; // if simple can only select 1
		Resource resource;
		NodeModel nodeModel = chartInfo.getNodeModel();
		
		int topRow = Integer.MAX_VALUE;
		Resource topResource = null;
		for (int i = 0; i < selectedResourcesOnTree.size(); i++) {
			resource = selectedResourcesOnTree.get(i);
			int row = getTreeRowForResource(resource);
			if (row < 0)
				row = nodeModel.getHierarchy().getIndexOfNode(nodeModel.search(resource),false);
			sel[i] = row;
			if (row < topRow) {
				topRow = row;
				topResource = resource;
			}
		}
		tree.clearSelection();		
		tree.setExpandsSelectedPaths(true);		
		if (simple && topResource != null) {
			tree.setSelectionRow(topRow);
			selectedResourcesOnTree.clear();
			selectedResourcesOnTree.add(topResource);
		} else {
			tree.setSelectionRows(sel);
		}
		tree.setExpandsSelectedPaths(true);
		tree.repaint();
		selecting = false;
	}

	private int getTreeRowForResource(Resource resource) {
		for (int row = 0; row < tree.getRowCount(); row++) {
			Object value = tree.getPathForRow(row).getLastPathComponent();
			if (value instanceof GraphicNode graphicNode && graphicNode.getNode().getImpl() == resource)
				return row;
		}
		return -1;
	}

	/** Restores chart selections after a same-session workspace reload. */
	public void restoreSelection(List<?> objects, List<Resource> resources) {
		selectedObjects = objects == null ? null : new ArrayList<>(objects);
		selectedResourcesFromTasks = resources == null ? new ArrayList<>() : new ArrayList<>(resources);
		setTreeSelection(resources == null ? java.util.Collections.emptyList() : resources);
		chartInfo.updateChart(selectedObjects, selectedResourcesOnTree);
	}

	public List<Object> getSelectedObjects() {
		return selectedObjects == null ? null : new ArrayList<>(selectedObjects);
	}

	public List<Resource> getSelectedResources() {
		return pathsToList(tree.getSelectionPaths());
	}

	public WorkspaceSetting createWorkspace(int context) {
		Workspace ws = new Workspace();
		ws.treeViewPosition = treeScrollPane.getViewport().getViewPosition();
		ws.tracesViewPosition = tracesScrollPane.getViewport().getViewPosition();
		return ws;
	}

	public void restoreWorkspace(WorkspaceSetting w, int context) {
		Workspace ws = (Workspace) w;
		treeScrollPane.getViewport().setViewPosition(ws.treeViewPosition);
		tracesScrollPane.getViewport().setViewPosition(ws.tracesViewPosition);
	}
	public static class Workspace implements WorkspaceSetting {
		private static final long serialVersionUID = -8581691622116505516L; 
		Point treeViewPosition;
		Point tracesViewPosition;
		public Point getTracesViewPosition() {
			return tracesViewPosition;
		}
		public void setTracesViewPosition(Point tracesViewPosition) {
			this.tracesViewPosition = tracesViewPosition;
		}
		public Point getTreeViewPosition() {
			return treeViewPosition;
		}
		public void setTreeViewPosition(Point treeViewPosition) {
			this.treeViewPosition = treeViewPosition;
		}
	}	
}
