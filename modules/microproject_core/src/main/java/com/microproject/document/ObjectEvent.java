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
package com.microproject.document;

import java.util.EventListener;
import java.util.EventObject;

import com.microproject.field.Field;
import com.microproject.undo.NodeUndoInfo;

/**
 *
 */
public class ObjectEvent extends EventObject {
	private static final long serialVersionUID = 2778399810760252048L;

    
	public Object getObject() {
		return object;
	}

	public boolean isUpdate() {
		return (eventType == UPDATE);
	}
	
	public boolean isDelete() {
		return (eventType == DELETE);
	}
	public boolean isCreate() {
		return (eventType == CREATE);
	}
	public int getType(){
		return eventType;
	}
	
    public NodeUndoInfo getInfo() {
        return info;
    }
	
	/**
	 * @param object The object to set.
	 */
	public void setObject(Object object) {
		this.object = object;
	}

    private static Object NULL_SOURCE = new Object();
	public static final int CREATE = 1;
	public static final int UPDATE = 0;
	public static final int DELETE = -1;
	
	private Object object;
	private int eventType;
	private NodeUndoInfo info;
	private Field field = null;
	private long publicationRevision = -1L;
	private DomainChangeSet changeSet;
	
	public static ObjectEvent getInstance(Object source) {
		ObjectEvent objectEvent = new ObjectEvent();
		objectEvent.source = source;
		return objectEvent;
	}
	
	public static ObjectEvent getInstance(Object source, Object object, int eventType, NodeUndoInfo info) {
			ObjectEvent objectEvent = getInstance(source);
			objectEvent.object = object;
			objectEvent.eventType = eventType;
			objectEvent.info = info;
			return objectEvent;
	}
	
	private void reset() {
		source = null;
		eventType = 0;
		object = null;
		info = null;
		field = null;
		publicationRevision = -1L;
		changeSet = null;
	}

	/** Everything committed under this event's publication revision, or null for legacy events. */
	public DomainChangeSet getChangeSet() {
		return changeSet;
	}

	public void setChangeSet(DomainChangeSet changeSet) {
		this.changeSet = changeSet;
	}

	/** Revision of the committed project publication carrying this event, or -1 for legacy events. */
	public long getPublicationRevision() {
		return publicationRevision;
	}

	public void setPublicationRevision(long publicationRevision) {
		this.publicationRevision = publicationRevision;
	}
	
	private ObjectEvent() {
		super(NULL_SOURCE); // it needs a source.  Will be modified later
		reset();
	}
	
	
	
	public interface Listener extends EventListener {
		public void objectChanged(ObjectEvent objectEvent);
	}	

	/**
	 * A listener that keeps part of the model in step with the facts, such as assignment rows in an
	 * outline. It receives the facts of a command before the commit, so its changes belong to the same
	 * revision and the same Undo step (#409). Applying a fact twice must change nothing.
	 */
	public interface ModelListener extends Listener { }
	/**
	 * @return Returns the field.
	 */
	public Field getField() {
		return field;
	}
	/**
	 * @param field The field to set.
	 */
	public void setField(Field field) {
		this.field = field;
	}
}
