package com.microproject.exchange;

import com.microproject.model.task.Project;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;

/** Optional native metadata; MSPDI always owns the exact scheduling instant. */
final class MpoCivilFinishDay {
	static final String ENTRY = "extensions/project-civil-finish-v1.txt";

	static byte[] capture(Project project, byte[] xml) {
		var marker = project.getCivilFinishDay();
		if (marker == null) return null;
		return (digest(xml) + "\n" + marker.day() + "\n" + marker.zone().getId()
			+ "\n" + marker.anchor()).getBytes(StandardCharsets.UTF_8);
	}

	static void restore(Project project, byte[] bytes, byte[] xml) {
		project.restoreCivilFinishDay(null);
		if (matchesProjection(bytes, xml)) project.restoreCivilFinishDay(readDeclaration(bytes));
	}

	static boolean matchesProjection(byte[] bytes, byte[] xml) {
		String[] parts = split(bytes);
		return parts != null && digest(xml).equals(parts[0]) && readDeclaration(bytes) != null;
	}

	/** Compare declarations semantically; unrelated XML changes can refresh only the witness. */
	static Project.CivilFinishDay readDeclaration(byte[] bytes) {
		String[] parts = split(bytes);
		if (parts == null) return null;
		try {
			return new Project.CivilFinishDay(LocalDate.parse(parts[1]),
				ZoneId.of(parts[2]), Long.parseLong(parts[3]));
		} catch (java.time.DateTimeException | IllegalArgumentException malformed) {
			return null;
		}
	}

	static byte[] comparisonBytes(byte[] archiveBytes) {
		var marker = readDeclaration(archiveBytes);
		return marker == null ? null : (marker.day() + "\n" + marker.zone().getId() + "\n"
			+ marker.anchor()).getBytes(StandardCharsets.UTF_8);
	}

	private static String[] split(byte[] bytes) {
		if (bytes == null || bytes.length > 512) return null;
		String[] parts = new String(bytes, StandardCharsets.UTF_8).split("\n", -1);
		return parts.length == 4 && parts[0].matches("[0-9a-f]{64}") ? parts : null;
	}

	private static String digest(byte[] xml) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(xml));
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException(impossible);
		}
	}
}
