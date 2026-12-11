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
package com.microproject.ui.view.pert;

import static com.microproject.ui.view.graph.GestureState.*;
import java.awt.geom.GeneralPath;
import java.util.List;

import com.microproject.ui.view.graph.GraphUI;
import com.microproject.ui.view.model.cache.GraphicDependency;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.network.NetworkInteractor;
import com.microproject.association.InvalidAssociationException;
import com.microproject.model.task.Task;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult;
import com.microproject.model.dependency.HasDependencies;
import com.microproject.util.Alert;

/**
 *
 */
public class PertInteractor extends NetworkInteractor {
	private static final long serialVersionUID = -7485349525136920460L;

	/**
	 * @param ui
	 */
	public PertInteractor(GraphUI ui) {
		super(ui);
	}

	
    protected boolean switchOnLinkCreation(double x, double y){
    	if (state!=BAR_SELECTION) return false;
		GraphicNode node=(GraphicNode)selected;
		GeneralPath shape=getShape(node);
		if (shape==null) return false;
		return (node.getNode().getImpl() instanceof HasDependencies&&!shape.contains(x,y));
    }
    public boolean executeAction(double x,double y){
    	if (super.executeAction(x,y)) return true;
    	if (selected==null) return false;
    	switch (state) {
		case LINK_CREATION:
			return createDependencyLink();
		case LINK_SELECTION:
			showDependencyPropertiesDialog((GraphicDependency)selected);
			return true;

    	}
    	return false;
    }

	private boolean createDependencyLink() {
		List<Long> endpointTaskIds = List.of();
		TaskCommandResult result;
		InvalidAssociationException refusal = null;
		if (sourceNode == null || destinationNode == null || sourceNode == destinationNode
				|| sourceNode.getNode() == null || destinationNode.getNode() == null
				|| !(sourceNode.getNode().getImpl() instanceof Task predecessor)
				|| !(destinationNode.getNode().getImpl() instanceof Task successor)) {
			result = new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "dependency-endpoint-unavailable");
		} else {
			endpointTaskIds = List.of(predecessor.getUniqueId(), successor.getUniqueId());
			try {
				result = TaskCommandGateway.createExplicitDependency(getGraph().getCache(), sourceNode, destinationNode, this, getGraph());
			} catch (InvalidAssociationException failure) {
				result = new TaskCommandResult(TaskCommandResult.Status.REJECTED, failure.getMessage());
				refusal = failure;
			}
		}
		RibbonCommandResult.Status status = switch (result.status()) {
		case CHANGED -> RibbonCommandResult.Status.CHANGED;
		case NO_CHANGE -> RibbonCommandResult.Status.NO_CHANGE;
		default -> RibbonCommandResult.Status.REJECTED;
		};
		GraphicManager manager = GraphicManager.getInstance(getGraph());
		if (manager != null)
			manager.recordUserCommandOutcome(new RibbonCommandResult("pert.dependency.create", status, result.reason(),
				endpointTaskIds, status == RibbonCommandResult.Status.CHANGED ? endpointTaskIds : List.of(), ""));
		// An alert may enter a nested EDT event loop. Publish the refused command first.
		if (refusal != null)
			Alert.error(refusal.getMessage());
		return status == RibbonCommandResult.Status.CHANGED || status == RibbonCommandResult.Status.NO_CHANGE;
	}

}

