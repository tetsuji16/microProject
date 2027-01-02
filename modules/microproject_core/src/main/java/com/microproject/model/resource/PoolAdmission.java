/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.resource;

import java.util.ArrayList;
import java.util.List;

import com.microproject.model.task.DocumentAdmission;

/** The resource pool of a document that is not open. It neither owns the resource lookup nor is offered for sharing. */
final class PoolAdmission implements DocumentAdmission.Registrations {
	private ResourcePool owner;
	private final List<ResourcePool> offered = new ArrayList<>();

	/** @return false outside an admission */
	static boolean holdOwner(ResourcePool pool) {
		PoolAdmission admission = current();
		if (admission != null) admission.owner = pool;
		return admission != null;
	}

	/** @return false outside an admission */
	static boolean holdOffer(ResourcePool pool) {
		PoolAdmission admission = current();
		if (admission != null) admission.offered.add(pool);
		return admission != null;
	}

	private static PoolAdmission current() {
		return DocumentAdmission.registrations(PoolAdmission.class, PoolAdmission::new);
	}

	@Override
	public Runnable publish() {
		ResourcePoolFactory factory = ResourcePoolFactory.getInstance();
		List<ResourcePool> added = new ArrayList<>();
		for (ResourcePool pool : offered) {
			if (factory.getResourcePools().contains(pool)) continue;
			factory.registerPool(pool);
			added.add(pool);
		}
		ResourcePool previous = owner == null ? null : ResourcePool.replaceGlobalPool(owner);
		return () -> {
			if (owner != null) ResourcePool.retireGlobalPool(owner, previous);
			factory.getResourcePools().removeAll(added);
		};
	}
}
