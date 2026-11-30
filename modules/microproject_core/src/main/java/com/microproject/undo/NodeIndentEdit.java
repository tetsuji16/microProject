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
package com.microproject.undo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.Schedule;

/**
 *
 */
public class NodeIndentEdit extends AbstractUndoableEdit{
	private static final long serialVersionUID = -3122105350482648298L;

	protected NodeModel model;
	protected List<Node> nodes;
	protected int deltaLevel;
	protected List<Position> beforePositions;
	protected List<Position> afterPositions;
	private Map<Schedule, Object> leafScheduleBackups;
	
	/**
	 * @param hierarchy
	 * @param nodes
	 * @param deltaLevel
	 */
	public NodeIndentEdit(NodeModel model, List<Node> nodes, int deltaLevel) {
		super();
		this.model = model;
		this.nodes = nodes;
		this.deltaLevel = deltaLevel;
	}

	public NodeIndentEdit(NodeModel model, List<Node> nodes, int deltaLevel,
			List<Position> beforePositions, List<Position> afterPositions) {
		this(model, nodes, deltaLevel);
		this.beforePositions = beforePositions;
		this.afterPositions = afterPositions;
	}
	
	public NodeIndentEdit(NodeModel model, List<Node> nodes, int deltaLevel,
			List<Position> beforePositions, List<Position> afterPositions,
			Map<Schedule, Object> leafScheduleBackups) {
		this(model, nodes, deltaLevel, beforePositions, afterPositions);
		this.leafScheduleBackups = leafScheduleBackups;
	}

	public void redo() throws CannotRedoException {
		super.redo();
		if (!restorePositions(afterPositions))
			model.indent(nodes, deltaLevel, NodeModel.EVENT);
	}
	public void undo() throws CannotUndoException {
		super.undo();
		if (!restorePositions(beforePositions))
			model.indent(nodes, -deltaLevel, NodeModel.EVENT);
		// A summary turned back into a leaf takes its rolled-up span; restore the leaf schedule it had.
		if (leafScheduleBackups != null)
			leafScheduleBackups.forEach((schedule, detail) -> schedule.restoreDetail(this, detail, false));
	}	
	public String getPresentationName() {
		return "NodeIndent";
	}

	private boolean restorePositions(List<Position> positions) {
		if (positions == null || positions.size() == 0)
			return false;
		// Group by parent identity (first-occurrence order), then restore each group by ascending index.
		Map<Node, List<Position>> identityGroups = new IdentityHashMap<>();
		List<List<Position>> byParent = new ArrayList<>();
		for (Position position : positions) {
			if (position == null || position.parent == null || position.node == null)
				continue;
			identityGroups.computeIfAbsent(position.parent, parent -> {
				List<Position> created = new ArrayList<>();
				byParent.add(created);
				return created;
			}).add(position);
		}
		for (List<Position> group : byParent) {
			group.sort(Comparator.comparingInt(position -> position.index));
			for (Position position : group) {
				List<Node> one = new ArrayList<>(1);
				one.add(position.node);
				int index = Math.max(0, Math.min(position.index, position.parent.getChildCount()));
				model.add(position.parent, one, index, NodeModel.EVENT);
			}
		}
		return true;
	}

	public static final class Position {
		public final Node parent;
		public final Node node;
		public final int index;

		public Position(Node parent, Node node, int index) {
			this.parent = parent;
			this.node = node;
			this.index = index;
		}
	}
}
