/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.menu.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.ListResourceBundle;

import org.junit.jupiter.api.Test;

/** Pins the typed token contract shared by the menu and tool-bar factories. */
class ResourceManagerStringListTest {
	@Test
	void stringListReturnsBundleTokensInOrderAsStrings() {
		ResourceManager manager = new ResourceManager(new ListResourceBundle() {
			@Override
			protected Object[][] getContents() {
				return new Object[][] { { "items", "File Edit\tView" } };
			}
		});

		List<String> tokens = manager.getStringList("items");

		assertEquals(List.of("File", "Edit", "View"), tokens);
	}

	@Test
	void stringListKeepsDelimitersWhenRequested() {
		ResourceManager manager = new ResourceManager(new ListResourceBundle() {
			@Override
			protected Object[][] getContents() {
				return new Object[][] { { "items", "File|Edit" } };
			}
		});

		List<String> tokens = manager.getStringList("items", "|", true);

		assertEquals(List.of("File", "|", "Edit"), tokens);
	}
}
