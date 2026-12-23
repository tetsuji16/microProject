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
package com.microproject.ui.view.spreadsheet.renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourceImpl;
import com.microproject.user.ApplicationUser;

/** Each license shows its own icon; an unknown license shows none (#952). */
class ResourceLicenseIndicatorTest {
	@Test
	void licenseAdministratorAndExternalSelectTheIcon() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ResourceIndicatorsComponent renderer = new ResourceIndicatorsComponent();
			assertShown(renderer, ApplicationUser.POWER_USER, true, true, renderer.userAdmin);
			assertShown(renderer, ApplicationUser.POWER_USER, false, true, renderer.userPowerUserExternal);
			assertShown(renderer, ApplicationUser.POWER_USER, false, false, renderer.userPowerUser);
			assertShown(renderer, ApplicationUser.LITE_USER, false, true, renderer.userLiteUserExternal);
			assertShown(renderer, ApplicationUser.LITE_USER, false, false, renderer.userLiteUser);
			assertShown(renderer, ApplicationUser.INACTIVE, false, false, renderer.userInactive);
			assertShown(renderer, -1, false, false, null);
		});
	}

	private static void assertShown(ResourceIndicatorsComponent renderer, int license, boolean administrator,
			boolean external, JLabel expected) {
		ResourceImpl resource = new ResourceImpl() {
			@Override public boolean isInTeam() { return false; }
			@Override public boolean isUser() { return true; }
			@Override public int getLicense() { return license; }
			@Override public boolean isAdministrator() { return administrator; }
			@Override public boolean isExternal() { return external; }
		};
		JPanel panel = new JPanel();
		renderer.setIndicators(resource, panel, new StringBuilder(), false, false);
		assertEquals(expected == null ? 0 : 1, panel.getComponentCount());
		if (expected != null) assertSame(expected, panel.getComponent(0));
	}
}
