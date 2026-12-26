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
package com.microproject.node;

import java.util.List;
import java.util.ListIterator;
import java.util.Collections;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;

import com.microproject.node.model.NodeModelUtil;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Task;
import com.microproject.persistence.data.DataObject;

/**
 * Bridge of the bridge pattern
 */
public class NodeBridge extends DefaultMutableTreeNode implements Node, com.microproject.transaction.ModelMemento.InheritedState {
	private static final long serialVersionUID = -1772673634118457225L;

	protected boolean virtual = false;
	protected boolean voidNode=false;
	protected boolean root=false;
	protected transient boolean lazyParent = false; // for subprojects
	/**
	 * Use NodeFactory instead
	 */
	NodeBridge(Object impl) {
		setImpl(impl);
	}
	/**
	 * Use NodeFactory instead
	 */
	NodeBridge(Object impl, boolean virtual) {
		this(impl);
		this.virtual = virtual;
	}

	/** The tree links and the implementation, which the Swing superclass keeps. */
	@Override
	public Object[] captureInheritedState() {
		int count = children == null ? 0 : children.size();
		Object[] state = new Object[count + 3];
		state[0] = parent;
		state[1] = userObject;
		state[2] = children;
		for (int i = 0; i < count; i++) state[i + 3] = children.get(i);
		return state;
	}

	@Override
	@SuppressWarnings("unchecked")
	public void restoreInheritedState(Object[] state) {
		parent = (DefaultMutableTreeNode) state[0];
		userObject = state[1];
		children = (java.util.Vector<TreeNode>) state[2];
		if (children == null) return;
		children.clear();
		for (int i = 3; i < state.length; i++) children.add((TreeNode) state[i]);
	}

	/**
	 * @see com.microproject.node.Node#isVirtual()
	 */
	public boolean isVirtual() {
		return virtual;
	}
	/**
	 * @param virtual
	 *            The virtual to set.
	 */
	public void setVirtual(boolean virtual) {
		this.virtual = virtual;
	}

	public boolean isVoid() {
		return voidNode;
	}
	public void setVoid(boolean voidNode) {
		this.voidNode = voidNode;
	}
	public boolean isRoot() {
		return root;
	}
	public void setRoot(boolean root) {
		this.root = root;
	}
	/**
	 * @see com.microproject.analysis.core.Node#getType()
	 */
	public Class<?> getType() throws NodeException {
		Object impl=getUserObject();
		if (impl == null)
			throw new NodeException("No Implementation");
		return impl.getClass();
	}
	/**
	 * @see com.microproject.analysis.core.Node#accept(com.microproject.analysis.core.NodeVisitor)
	 */
	public void accept(NodeVisitor visitor) {
		visitor.accept(this);
	}

	public String toString() {
		Object impl=getUserObject();
		if (impl == null)
			return "null";
		return impl.toString();
	}
	/**
	 * @return Returns the impl.
	 */
	public Object getImpl() {
		return getUserObject();
	}
	public void setImpl(Object impl) {
		virtual=(impl instanceof GroupNodeImpl);
		voidNode=(impl instanceof VoidNodeImpl);
		setUserObject(impl);
	}

    public ListIterator<TreeNode> childrenIterator(){
	return (children==null)?Collections.<TreeNode>emptyList().listIterator():children.listIterator();
    }
    public ListIterator<TreeNode> childrenIterator(int i){
	return (children==null)?Collections.<TreeNode>emptyList().listIterator(i):children.listIterator(i);
    }
    public List getChildren(){
    	return children;
    }


    public boolean isIndentable(int value){
    	if (!(value==1||value==-1)) return false;
    	return !root&&!voidNode&&!virtual&&!(getImpl() instanceof Assignment);
    }


    public boolean canBeChildOf(Node p){
    	if (p.isVoid())
    		return false;
    	return NodeModelUtil.canBeChildOf(p,this);
    }

	public boolean isDirty() {
		Object impl=getImpl();
		return impl instanceof DataObject dataObject && dataObject.isDirty();
	}
	public void setDirty(boolean dirty) {
		Object impl=getImpl();
		if (impl instanceof DataObject dataObject) dataObject.setDirty(dirty);
	}
	public final boolean isLazyParent() {
		return getImpl() instanceof LazyParent;
	}

	public final boolean isValidLazyParent() {
		return getImpl() instanceof LazyParent lazyParent && lazyParent.isValid();
	}

	public boolean hasNumber(){
		Object impl=getImpl();
		return  impl instanceof Task || impl instanceof Resource;
	}

	protected int subprojectLevel;
	public int getSubprojectLevel() {
		return subprojectLevel;
	}
	public void setSubprojectLevel(int subprojectLevel) {
		this.subprojectLevel = subprojectLevel;
	}
	public boolean isInSubproject(){
		return getSubprojectLevel()>0;
	}


}
