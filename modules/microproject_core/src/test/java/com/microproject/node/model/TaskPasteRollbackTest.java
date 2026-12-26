package com.microproject.node.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.undo.DataFactoryUndoController;

/** A paste that fails while registering a descendant must leave no partial hierarchy, task or Undo state. */
class TaskPasteRollbackTest {
	private static final class FailingTask extends NormalTask {
		private static final long serialVersionUID = 1L;
		private boolean armed;
		FailingTask(Project project) { super(project); }
		void arm() { armed = true; }
		@Override public void markTaskAsNeedingRecalculation() {
			if (armed) { armed = false; throw new IllegalStateException("injected paste failure"); } // one-shot
			super.markTaskAsNeedingRecalculation();
		}
	}

	@Test
	void failureWhileRegisteringALaterTaskRestoresHierarchyTasksTransactionAndUndo() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("paste-rollback", undoController), undoController);
		project.initialize(false, false);
		DefaultNodeModel model = (DefaultNodeModel) project.getTaskModel();
		model.getHierarchy().setNbEndVoidNodes(0);
		Node root = (Node) model.getHierarchy().getRoot();
		NormalTask existing = project.createScriptedTask();
		existing.setName("Existing");
		undoController.clear();

		NormalTask first = new NormalTask(project);
		first.setName("Pasted first");
		FailingTask second = new FailingTask(project);
		second.setName("Pasted second");
		second.arm();
		Node firstNode = NodeFactory.getInstance().createNode(first);
		Node secondNode = NodeFactory.getInstance().createNode(second);

		List<Task> tasksBefore = List.copyOf(project.getTaskList());
		int childrenBefore = root.getChildCount();
		int depthBefore = project.getMultipleTransactionManager().getDepth();

		assertThrows(RuntimeException.class,
			() -> model.paste(root, List.of(firstNode, secondNode), 0, NodeModel.NORMAL | NodeModel.UNDO));

		assertEquals(childrenBefore, root.getChildCount(), "no pasted root may remain attached");
		assertEquals(tasksBefore, project.getTaskList(), "tasks registered before the failure must be removed");
		assertNull(firstNode.getParent());
		assertNull(secondNode.getParent());
		assertEquals(depthBefore, project.getMultipleTransactionManager().getDepth(), "the multiple-transaction bracket must be balanced");
		assertFalse(undoController.canUndo(), "a failed paste must not leave an Undo entry");
	}

	@Test
	void listenerFailureDuringThePasteTakesTheRowsBack() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("paste-commit", undoController), undoController);
		project.initialize(false, false);
		DefaultNodeModel model = (DefaultNodeModel) project.getTaskModel();
		model.getHierarchy().setNbEndVoidNodes(0);
		Node root = (Node) model.getHierarchy().getRoot();
		NormalTask pasted = new NormalTask(project);
		pasted.setName("Pasted");
		Node pastedNode = NodeFactory.getInstance().createNode(pasted);
		model.getHierarchy().addHierarchyListener(new com.microproject.node.event.HierarchyListener() {
			@Override public void nodesChanged(com.microproject.node.event.HierarchyEvent e) { }
			@Override public void nodesInserted(com.microproject.node.event.HierarchyEvent e) {
				throw new IllegalStateException("injected observer failure");
			}
			@Override public void nodesRemoved(com.microproject.node.event.HierarchyEvent e) { }
			@Override public void structureChanged(com.microproject.node.event.HierarchyEvent e) { }
		});
		int depthBefore = project.getMultipleTransactionManager().getDepth();

		assertThrows(RuntimeException.class,
			() -> model.paste(root, List.of(pastedNode), 0, NodeModel.NORMAL | NodeModel.UNDO));

		// The views read the rows after the commit, so nothing of a paste that did not commit is on screen (#410).
		assertNull(pastedNode.getParent());
		assertFalse(project.getTaskList().contains(pasted));
		assertFalse(undoController.canUndo());
		assertEquals(depthBefore, project.getMultipleTransactionManager().getDepth());
	}
}
