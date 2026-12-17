/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Path helpers that keep persisted Windows paths portable on non-Windows CI. */
public final class FilePathUtils {
	private FilePathUtils() {
	}

	public static String canonicalPath(String fileName) {
		if (fileName == null || fileName.isBlank())
			return fileName;
		if (isWindowsPath(fileName))
			return canonicalWindowsPath(fileName);
		try {
			return new File(fileName).getCanonicalPath();
		} catch (IOException exception) {
			return new File(fileName).getAbsolutePath();
		}
	}

	/** Compares two local project paths using one cross-platform identity rule. */
	public static boolean sameFileIdentity(String first, String second) {
		if (first == null || second == null || first.isBlank() || second.isBlank())
			return false;
		if (isWindowsPath(first) && isWindowsPath(second))
			return canonicalWindowsPath(first).equalsIgnoreCase(canonicalWindowsPath(second));
		try {
			return new File(first).getCanonicalFile().equals(new File(second).getCanonicalFile());
		} catch (IOException exception) {
			return new File(first).getAbsoluteFile().equals(new File(second).getAbsoluteFile());
		}
	}

	public static String fileName(String fileName) {
		if (fileName == null || fileName.isBlank())
			return fileName;
		String normalized = fileName.replace('\\', '/');
		return normalized.substring(normalized.lastIndexOf('/') + 1);
	}

	public static String relativePath(String parentFileName, String childFileName) {
		if (isWindowsPath(parentFileName) && isWindowsPath(childFileName))
			return windowsRelativePath(parentFileName, childFileName);
		try {
			File parentFile = new File(parentFileName).getCanonicalFile();
			File childFile = new File(childFileName).getCanonicalFile();
			if (parentFile.toPath().getParent() != null
					&& parentFile.toPath().getRoot().equals(childFile.toPath().getRoot()))
				return parentFile.toPath().getParent().relativize(childFile.toPath()).toString();
		} catch (IOException | IllegalArgumentException exception) {
			// Fall through to the canonical absolute path.
		}
		return childFileName;
	}

	/** A drive path such as {@code C:\plans} or a UNC path such as {@code \\server\share\plans}. */
	private static final Pattern WINDOWS_ROOT = Pattern.compile("(?i)^(?:[a-z]:[\\\\/]|[\\\\/]{2}[^\\\\/]+[\\\\/]+[^\\\\/]+(?:[\\\\/]|$))");

	private static boolean isWindowsPath(String value) {
		return value != null && WINDOWS_ROOT.matcher(value).find();
	}

	/** The normalized root: {@code C:\} for a drive, {@code \\server\share\} for a UNC path. */
	private static String windowsRoot(String normalized) {
		Matcher matcher = WINDOWS_ROOT.matcher(normalized);
		if (!matcher.find())
			throw new IllegalArgumentException("Not a Windows path: " + normalized);
		String root = matcher.group().replaceAll("\\\\+$", "");
		if (root.length() == 2 && root.charAt(1) == ':')
			return root + "\\";
		String[] parts = root.substring(2).split("\\\\+");
		return "\\\\" + parts[0] + "\\" + parts[1] + "\\";
	}

	private static String canonicalWindowsPath(String value) {
		if (File.separatorChar == '\\') {
			try {
				return Path.of(value).toRealPath().toString();
			} catch (IOException | InvalidPathException ignored) {
				// Nonexistent paths still receive deterministic lexical normalization.
			}
		}
		return normalizeWindowsPath(value);
	}

	private static String normalizeWindowsPath(String value) {
		String normalized = value.replace('/', '\\');
		String root = windowsRoot(normalized);
		Matcher matcher = WINDOWS_ROOT.matcher(normalized);
		matcher.find();
		String[] parts = normalized.substring(matcher.end()).split("\\\\+");
		List<String> result = new ArrayList<>(parts.length);
		for (String part : parts) {
			if (part.isEmpty() || ".".equals(part))
				continue;
			if ("..".equals(part)) {
				if (!result.isEmpty())
					result.remove(result.size() - 1);
				continue;
			}
			result.add(part);
		}
		return root + String.join("\\", result);
	}

	private static String windowsRelativePath(String parentFileName, String childFileName) {
		String parent = normalizeWindowsPath(parentFileName);
		String child = normalizeWindowsPath(childFileName);
		String root = windowsRoot(parent);
		if (!root.equalsIgnoreCase(windowsRoot(child)))
			return child;
		String[] parentParts = parent.substring(root.length()).split("\\\\");
		String[] childParts = child.substring(root.length()).split("\\\\");
		int common = 0;
		while (common < parentParts.length && common < childParts.length
				&& parentParts[common].equalsIgnoreCase(childParts[common]))
			common++;
		int parentSteps = Math.max(0, parentParts.length - 1 - common);
		int childSteps = childParts.length - common;
		List<String> result = new ArrayList<>(parentSteps + childSteps);
		for (int i = common; i < parentParts.length - 1; i++)
			result.add("..");
		for (int i = common; i < childParts.length; i++)
			result.add(childParts[i]);
		return String.join("\\", result);
	}
}
