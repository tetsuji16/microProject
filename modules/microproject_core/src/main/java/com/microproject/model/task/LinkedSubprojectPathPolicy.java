/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.task;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides whether a linked subproject path read from a master file may be opened automatically
 * (#1879). The path comes from the file (POD serialized task data, the MPP/MSPDI SubprojectFile
 * imported by {@code MspImporter}, or an MPO manifest), so it is untrusted:
 * <ul>
 * <li>UNC and device paths ({@code \\server\share}, {@code //server/share}, {@code \\?\...}) are
 * always refused. Even checking whether such a file exists makes Windows connect to that server
 * and can send the user's credentials.</li>
 * <li>An absolute path below the folder of the master file opens as before.</li>
 * <li>Any other path, a relative path (it would resolve against the working folder), or a master
 * that has no file yet, needs the user's confirmation before it is opened.</li>
 * </ul>
 * The decision is lexical: it never touches the file system, so classifying a path cannot itself
 * reach a remote server. MPO embedded child projects are rewritten to a private extraction folder
 * before this point and are classified like any other path.
 */
public final class LinkedSubprojectPathPolicy {
	public enum Decision { OPEN, CONFIRM, REFUSE }

	private static final Set<String> TRUSTED_FOLDERS = ConcurrentHashMap.newKeySet();

	private LinkedSubprojectPathPolicy() {
	}

	/**
	 * Trusts a folder that this process created to extract embedded MPO child projects; the
	 * extracted children are linked from that folder, not from the master file's folder.
	 */
	public static void trustExtractionFolder(String folder) {
		if (folder != null && !folder.isBlank())
			TRUSTED_FOLDERS.add(folder);
	}

	public static void forgetExtractionFolder(String folder) {
		if (folder != null)
			TRUSTED_FOLDERS.remove(folder);
	}

	public static Decision classify(String masterFile, String linkedFile) {
		if (linkedFile == null || linkedFile.isBlank())
			return Decision.CONFIRM;
		String linked = linkedFile.trim().replace('/', '\\');
		if (linked.startsWith("\\\\"))
			return Decision.REFUSE;
		ParsedPath child = parse(linked);
		if (child == null)
			return Decision.CONFIRM;
		if (isExtractionPath(child)) return Decision.OPEN;
		if (masterFile == null || masterFile.isBlank())
			return Decision.CONFIRM;
		ParsedPath master = parse(masterFile.trim().replace('/', '\\'));
		if (master == null || master.parts().isEmpty())
			return Decision.CONFIRM;
		return isBelow(master.root(), master.parts().subList(0, master.parts().size() - 1), child)
			? Decision.OPEN : Decision.CONFIRM;
	}

	/** An embedded project extracted here does not survive closing its owner. */
	public static boolean isExtractionPath(String fileName) {
		if (fileName == null || fileName.isBlank()) return false;
		String normalized = fileName.trim().replace('/', '\\');
		if (normalized.startsWith("\\\\")) return false;
		ParsedPath child = parse(normalized);
		return child != null && isExtractionPath(child);
	}

	private static boolean isExtractionPath(ParsedPath child) {
		for (String trusted : TRUSTED_FOLDERS) {
			ParsedPath folder = parse(trusted.trim().replace('/', '\\'));
			if (folder != null && isBelow(folder.root(), folder.parts(), child))
				return true;
		}
		return false;
	}

	/** Compare absolute local paths using only the allowance policy's path syntax, not disk IO. */
	static boolean sameLocalPathLexically(String first, String second) {
		ParsedPath left = parseAbsoluteLocalPath(first);
		ParsedPath right = parseAbsoluteLocalPath(second);
		if (left == null || right == null || left.parts().size() != right.parts().size()) return false;
		boolean ignoreCase = left.root().length() == 2;
		if (!sameText(left.root(), right.root(), ignoreCase)) return false;
		for (int i = 0; i < left.parts().size(); i++) {
			if (!sameText(left.parts().get(i), right.parts().get(i), ignoreCase)) return false;
		}
		return true;
	}

	private static ParsedPath parseAbsoluteLocalPath(String fileName) {
		if (fileName == null || fileName.isBlank()) return null;
		String path = fileName.trim().replace('/', '\\');
		return path.startsWith("\\\\") ? null : parse(path);
	}

	private static boolean isBelow(String root, List<String> folder, ParsedPath child) {
		boolean ignoreCase = root.length() == 2; // drive-letter paths are case-insensitive
		if (!sameText(root, child.root(), ignoreCase) || child.parts().size() <= folder.size())
			return false;
		for (int i = 0; i < folder.size(); i++)
			if (!sameText(folder.get(i), child.parts().get(i), ignoreCase))
				return false;
		return true;
	}

	private record ParsedPath(String root, List<String> parts) { }

	/** Splits an absolute path into its root and normalized names; null for relative or escaping paths. */
	private static ParsedPath parse(String path) {
		String root;
		String rest;
		if (path.length() >= 3 && Character.isLetter(path.charAt(0)) && path.charAt(1) == ':' && path.charAt(2) == '\\') {
			root = path.substring(0, 2).toLowerCase(Locale.ROOT);
			rest = path.substring(3);
		} else if (path.startsWith("\\")) {
			root = "\\";
			rest = path.substring(1);
		} else {
			return null;
		}
		List<String> parts = new ArrayList<>();
		for (String part : rest.split("\\\\+")) {
			if (part.isEmpty() || ".".equals(part))
				continue;
			if ("..".equals(part)) {
				if (parts.isEmpty())
					return null;
				parts.remove(parts.size() - 1);
				continue;
			}
			parts.add(part);
		}
		return new ParsedPath(root, parts);
	}

	private static boolean sameText(String first, String second, boolean ignoreCase) {
		return ignoreCase ? first.equalsIgnoreCase(second) : first.equals(second);
	}
}
