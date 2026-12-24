/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a GUI test that sends no mouse or keyboard input and reads nothing from the desktop, because its windows
 * paint into a picture of their own. Another window in front of them cannot change its result. Never put it on a
 * test that uses {@code Robot}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface WithoutDesktop {
}
