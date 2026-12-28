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
package com.microproject.model.task;
import java.util.EventListener;


/**
 * Listener for project name, group-dirty and committed resource-pool binding changes.
 *
 * <p>{@code Project} keeps its listeners in registration order. Each notification builds
 * one {@code ProjectEvent} and passes that same instance to every listener of the fire,
 * in registration order, on the calling thread.
 * {@code Project#getProjectListeners()} returns the registered listeners in reverse
 * registration order (most recently added first).
 *
 * <p>Look listeners up by exact type only: {@code Project#getProjectListeners(Class)}
 * recognizes {@code ProjectListener.class}; an {@code EventListener.class} request
 * returns an empty array rather than matching the subtype.
 * Callbacks run synchronously on the thread that performs the mutation; this interface
 * does not impose an event-thread or transaction context.
 *
 * <p>{@code nameChanged} fires after the project name is replaced and the event's old
 * value is the previous name. {@code groupDirtyChanged} fires when the group dirty flag
 * is toggled and the event's old value is the previous flag. Add a callback here only
 * together with an update of every implementor and the dispatch in {@code Project}.
 */
public interface ProjectListener extends EventListener{
    public void nameChanged(ProjectEvent e);
    public void groupDirtyChanged(ProjectEvent e);
    /** A committed resource-pool binding changed; the old value is the prior ResourcePool. */
    default void resourcePoolChanged(ProjectEvent e) { }
}
