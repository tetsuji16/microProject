/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.util;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.Set;

/** Identity-keyed weak backlinks; equals never aliases two cleared references. */
public final class WeakIdentityReference<T> extends WeakReference<T> {
    private final int hash;

    public WeakIdentityReference(T referent, ReferenceQueue<? super T> queue) {
        super(Objects.requireNonNull(referent), queue);
        hash = System.identityHashCode(referent);
    }

    @Override
    public int hashCode() { return hash; }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        T referent = get();
        return referent != null && other instanceof WeakIdentityReference<?> reference
                && referent == reference.get();
    }

    /** Called under the owning registry's lock; removal uses the original reference identity. */
    public static void prune(Set<?> references, ReferenceQueue<?> queue) {
        if (queue == null) return;
        Reference<?> reference;
        while ((reference = queue.poll()) != null) references.remove(reference);
    }
}
