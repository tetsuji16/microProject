package com.microproject.ui.menu;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MenuPropertiesEncodingTest {
	@Test
	void menuPropertiesContainNoReplacementCharacter() throws Exception {
		URL base = MenuPropertiesEncodingTest.class.getResource("/com/microproject/ui/menu/menu.properties");
		Path dir = Path.of(base.toURI()).getParent();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "menu*.properties")) {
			for (Path file : files) {
				String name = file.getFileName().toString();
				if (name.equals("menu_it2.properties") || name.startsWith("menu_zh_CN1") || name.startsWith("menu_zh_CN3"))
					continue;
				String text = Files.readString(file, StandardCharsets.UTF_8);
				assertFalse(text.indexOf('\uFFFD') >= 0, name + " contains U+FFFD");
			}
		}
	}
}