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
package com.microproject.model.resource;

import java.util.ArrayList;

import com.microproject.node.model.DefaultNodeModel;
import com.microproject.undo.DataFactoryUndoController;



/**
 *
 */
public class ResourcePoolFactory {
	private static ResourcePoolFactory instance = null;
	private final ArrayList<ResourcePool> resourcePools = new ArrayList<>();
	public static ResourcePoolFactory getInstance() {
		if (instance == null)
			instance = new ResourcePoolFactory();
		return instance;
	}

	public ResourcePool createResourcePool(String name,DataFactoryUndoController undo) {
		ResourcePool resourcePool=ResourcePool.createRourcePool(name, undo);
		addPool(resourcePool);
		((DefaultNodeModel)resourcePool.getResourceOutline()).setDataFactory(resourcePool);
		((DefaultNodeModel)resourcePool.getResourceOutline()).setUndoController(resourcePool.getUndoController());

		return resourcePool;
	}

	/**
	 * @return Returns the resourcePools.
	 */
	public ArrayList<ResourcePool> getResourcePools() {
		return resourcePools;
	}

	/** Makes an already-open project's pool available to the new-project dialog. */
	public void registerPool(ResourcePool pool) {
		if (pool != null && !resourcePools.contains(pool))
			addPool(pool);
	}
	
    /** Retire a published pool only after its last project owner has been detached. */
    public void retireClosedPool(ResourcePool pool) {
        if (pool == null) return;
        com.microproject.transaction.ProjectMutationState.coordinated(() -> {
            if (!pool.getProjects().isEmpty()) return;
            resourcePools.removeIf(candidate -> candidate == pool);
            ResourcePool replacement = null;
            for (int i = resourcePools.size() - 1; i >= 0; i--) {
                ResourcePool candidate = resourcePools.get(i);
                if (!candidate.getProjects().isEmpty()) {
                    replacement = candidate;
                    break;
                }
            }
            ResourcePool.retireGlobalPool(pool, replacement);
        });
    }

	private void addPool(ResourcePool pool) {
		if (!PoolAdmission.holdOffer(pool)) resourcePools.add(pool);
	}
	
}
