package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.List;

import org.junit.jupiter.api.Test;

class ApplicationStartupFactoryOptionsTest {
	@Test
	void commandLineFileArgumentsRemainLocalOpenTargets() {
		HashMap<String, Object> options = ApplicationStartupFactory.extractOpts(
			new String[] { "plan.mpo", "baseline.pod" });

		assertEquals(List.of("plan.mpo", "baseline.pod"), options.get("fileNames"));
	}

	@Test
	void applicationStartupFactoryReceivesTheExactOrderedLocalTargets() {
		String[] argv = { "first plan.mpo", "--font", "Yu_Gothic",
			"--fileNames", "/tmp/work", "books/second.xlsx", "first plan.mpo",
			"--other", "value", "--fileNames", "file:///tmp/Third%20Plan.mpp", "last.planner" };
		var startup = new ApplicationStartupFactory(argv);
		assertArrayEquals(new String[] { "first plan.mpo", "/tmp/work books/second.xlsx",
			"first plan.mpo", "file:///tmp/Third%20Plan.mpp", "last.planner" }, startup.projectUrls);
		assertEquals("Yu_Gothic", startup.opts.get("font"));
		assertEquals("value", startup.opts.get("other"));
	}

	@Test
	void emptyFileGroupsDoNotDisableTheNormalNoFileStartupPath() {
		var startup = new ApplicationStartupFactory(new String[] { null, "", "--fileNames", "--font", "Monospaced" });
		assertNull(startup.projectUrls);
		assertEquals("Monospaced", startup.opts.get("font"));
		assertEquals("one.mpo", ApplicationStartupFactory.extractOpts(new String[] {
			"--fileNames", "one.mpo" }).get("fileNames"));
	}

	@Test
	void retiredServerStartupFlagsAreRejectedEvenWithoutValues() {
		assertThrows(IllegalArgumentException.class,
			() -> ApplicationStartupFactory.extractOpts(new String[] { "--serverUrl" }));
		assertThrows(IllegalArgumentException.class,
			() -> ApplicationStartupFactory.extractOpts(new String[] { "ordinary.mpo", "--credentials" }));
		assertThrows(IllegalArgumentException.class,
			() -> ApplicationStartupFactory.extractOpts(new String[] { "https://example.test", "login", "user", "password" }));
		assertThrows(IllegalArgumentException.class,
			() -> ApplicationStartupFactory.extractOpts(new String[] { "--projectId", "42" }));
		assertThrows(IllegalArgumentException.class,
			() -> new ApplicationStartupFactory(new HashMap<>(java.util.Map.of("credentials", "secret"))));
	}
}
