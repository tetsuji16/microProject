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
package com.microproject.model.snapshot;
import java.io.Serializable;

/**
 * Marker for the project state captured by {@link Snapshottable}.
 *
 * <p>A snapshot is stored under a {@link Snapshottable#BASELINE}-style {@code Integer}
 * id and is serialized as its concrete class, so this interface deliberately declares
 * no members. Concrete implementations own their serialized class descriptors and
 * fields. MPO stores snapshot values in MSPDI and JSON sidecars rather than Java-
 * serializing {@code DataSnapshot} objects.
 *
 * <p>Implementations are {@link Serializable} and {@link Cloneable}; concrete snapshot
 * classes used by Java-serialized formats must preserve their own serialized shape.
 * Cloning behavior belongs to the {@link Snapshottable} implementation. Keep this
 * interface a marker so implementations stay free to choose their own representation.
 */
public interface DataSnapshot extends Serializable,Cloneable {
}
