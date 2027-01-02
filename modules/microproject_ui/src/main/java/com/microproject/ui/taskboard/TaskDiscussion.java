/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.model.task.Project;
import com.microproject.model.workboard.WorkBoardData;
import com.microproject.model.workboard.WorkBoardData.Attachment;
import com.microproject.model.workboard.WorkBoardData.Comment;

/** One document's discussion. References are data, never executable links or copied files. */
final class TaskDiscussion {
	static final String BUNDLE = "com.microproject.ui.taskboard.TaskDiscussionLabels";

	static String text(String key) {
		return text(key, java.util.Locale.getDefault());
	}

	static String text(String key, java.util.Locale language) {
		return java.util.ResourceBundle.getBundle(BUNDLE, language,
				java.util.ResourceBundle.Control.getNoFallbackControl(java.util.ResourceBundle.Control.FORMAT_PROPERTIES)).getString(key);
	}

	record Person(long id, String name) {
		@Override public String toString() { return name + " (#" + id + ")"; }
	}

	static List<Person> people(Project p) {
		if (p.getResourcePool() == null) return List.of();
		return p.getResourcePool().getResourceList().stream()
				.filter(r -> r != null && r.getUniqueId() != 0 && r.isLabor())
				.map(r -> new Person(r.getUniqueId(), PrivacyDisplayMode.resourceName(p, r))).toList();
	}

	/** Re-read the live owner, task and people on commit (a draft is not a model snapshot). */
	static WorkBoardData append(Project p, long task, long author, String text, List<Long> mentions,
			String relativePath) {
		if (mentions == null || mentions.size() > WorkBoardData.MAX_RECORDS || text == null
				|| text.length() > WorkBoardData.MAX_TEXT_CHARS || p.getWorkBoardData().comments().size() >= WorkBoardData.MAX_RECORDS
				|| PrivacyDisplayMode.isMasked(p) || p.isReadOnly() || task == 0 || text.isBlank()
				|| p.getTaskList().stream().noneMatch(t -> t.getUniqueId() == task && !t.isSummary()))
			throw new IllegalArgumentException();
		var ids = new HashSet<Long>();
		for (Person person : people(p)) ids.add(person.id());
		if (!ids.contains(author) || !ids.containsAll(mentions)
				|| new HashSet<>(mentions).size() != mentions.size()) throw new IllegalArgumentException();
		var data = p.getWorkBoardData();
		var files = new ArrayList<>(data.attachments());
		var refs = new ArrayList<String>();
		if (relativePath != null && !relativePath.isBlank()) {
			String path = portablePath(relativePath);
			Attachment file = files.stream().filter(f -> f.path().equals(path)).findFirst().orElse(null);
			if (file == null) {
				if (files.size() >= WorkBoardData.MAX_RECORDS) throw new IllegalArgumentException();
				file = new Attachment(UUID.randomUUID().toString(), path.substring(path.lastIndexOf('/') + 1), path);
				files.add(file);
			}
			refs.add(file.id());
		}
		var comments = new ArrayList<>(data.comments());
		comments.add(new Comment(UUID.randomUUID().toString(), task, author, text.strip(),
				System.currentTimeMillis(), mentions, refs));
		return new WorkBoardData(data.projectId(), data.columns(), data.visibleTaskIds(), data.cardFields(),
				data.todayLists(), data.tasks(), data.labels(), data.sprints(), data.actuals(), data.goals(),
				comments, files, data.history());
	}

	static String portablePath(String input) {
		if (input == null || input.length() > 4096 || !input.equals(input.strip())) throw new IllegalArgumentException();
		String path = input.replace('\\', '/');
		if (path.isEmpty() || path.indexOf(':') >= 0 || path.chars().anyMatch(Character::isISOControl))
			throw new IllegalArgumentException();
		for (String part : path.split("/", -1)) {
			if (part.isEmpty() || part.endsWith(".") || part.endsWith(" ") || part.length() > 255
					|| part.chars().anyMatch(c -> "<>\"|?*".indexOf(c) >= 0))
				throw new IllegalArgumentException();
			String stem = part.split("\\.", 2)[0].stripTrailing().toUpperCase(java.util.Locale.ROOT);
			if (stem.matches("CON|PRN|AUX|NUL|CONIN\\$|CONOUT\\$|(COM|LPT)[1-9¹²³]")) throw new IllegalArgumentException();
		}
		return path;
	}

	/** Only when explicitly requested. No network paths, opening files, or following links below the document's folder. */
	static boolean hasLocalFile(String document, String reference) {
		if (document == null || isNetworkPath(document)) return false;
		try {
			Path location = Path.of(document);
			if (!location.isAbsolute() || location.getParent() == null) return false;
			Path base = location.getParent();
			if (!base.equals(base.normalize())) return false;
			Path target = Path.of(portablePath(reference));
			// The document is already open from this folder: links above it, such as /var on macOS
			// or a junction to another drive, are resolved unless they lead to a network share.
			Path path = base.toRealPath();
			if (isNetworkPath(path.toString())) return false;
			for (int i = 0; i < target.getNameCount(); i++) {
				path = path.resolve(target.getName(i));
				var entry = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
				if (entry.isSymbolicLink() || entry.isOther()) return false;
				if (i + 1 == target.getNameCount()) return entry.isRegularFile();
				if (!entry.isDirectory()) return false;
			}
			return false;
		} catch (IllegalArgumentException | IOException | SecurityException unavailable) {
			return false;
		}
	}

	private static boolean isNetworkPath(String path) {
		return path.replace('\\', '/').startsWith("//");
	}

	private TaskDiscussion() {}
}
