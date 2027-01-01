/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import java.awt.BorderLayout;
import javax.swing.BoxLayout;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

import com.microproject.i18n.Messages;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.model.task.Project;
import com.microproject.model.workboard.WorkBoardData;
import com.microproject.model.workboard.WorkBoardData.Attachment;

/** The selected card's local discussion. Reading and cancelling a draft leave the project untouched. */
final class TaskDiscussionPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private final Project project;
	private final long task;
	private final JTextArea history = new JTextArea(6, 46);
	private final JTextArea message = new JTextArea(3, 32);
	private final JTextField file = new JTextField();
	private final JComboBox<TaskDiscussion.Person> author;
	private final JList<TaskDiscussion.Person> mentions;
	private final JButton check = new JButton(label("check"));
	private final JLabel feedback = new JLabel(" ");
	private Map<String, Boolean> checked = Map.of();

	TaskDiscussionPanel(Project project, long task, Predicate<WorkBoardData> apply) {
		super(new BorderLayout(6, 6));
		this.project = project;
		this.task = task;
		if (PrivacyDisplayMode.isMasked(project)) {
			author = new JComboBox<>();
			mentions = new JList<>();
			JLabel hidden = new JLabel(label("masked"));
			hidden.setName("discussionMasked");
			add(hidden, BorderLayout.CENTER);
			return;
		}
		var people = TaskDiscussion.people(project).toArray(TaskDiscussion.Person[]::new);
		author = new JComboBox<>(people);
		mentions = new JList<>(people);
		var plain = new javax.swing.DefaultListCellRenderer();
		plain.putClientProperty("html.disable", Boolean.TRUE);
		author.setRenderer(plain);
		mentions.setCellRenderer(plain);
		mentions.setVisibleRowCount(3);
		history.setEditable(false);
		history.setLineWrap(true);
		history.setWrapStyleWord(true);
		history.setName("discussionHistory");
		message.setLineWrap(true);
		message.setWrapStyleWord(true);
		message.setName("discussionText");
		author.setName("discussionAuthor");
		mentions.setName("discussionMentions");
		file.setName("discussionAttachment");
		add(new JScrollPane(history), BorderLayout.CENTER);
		JPanel form = new JPanel();
		form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
		form.add(row("author", author));
		form.add(row("mentions", new JScrollPane(mentions), mentions));
		form.add(row("text", new JScrollPane(message), message));
		form.add(row("file", file));
		JPanel buttons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING));
		JButton post = new JButton(label("post"));
		post.setName("discussionPost");
		post.setEnabled(!project.isReadOnly() && people.length > 0);
		check.setName("discussionCheck");
		buttons.add(post);
		buttons.add(check);
		JPanel south = new JPanel(new BorderLayout());
		south.add(form, BorderLayout.CENTER);
		JPanel foot = new JPanel(new BorderLayout());
		foot.add(feedback, BorderLayout.CENTER);
		foot.add(buttons, BorderLayout.SOUTH);
		south.add(foot, BorderLayout.SOUTH);
		add(south, BorderLayout.SOUTH);
		if (people.length == 0) feedback.setText(label("noAuthor"));
		post.addActionListener(event -> {
			var who = (TaskDiscussion.Person) author.getSelectedItem();
			if (who == null) return;
			try {
				var update = TaskDiscussion.append(project, task, who.id(), message.getText(),
						mentions.getSelectedValuesList().stream().map(TaskDiscussion.Person::id).toList(), file.getText());
				if (!apply.test(update)) return;
			} catch (IllegalArgumentException refused) {
				feedback.setText(label("invalid"));
				return;
			}
			message.setText("");
			file.setText("");
			mentions.clearSelection();
			feedback.setText(label("posted"));
			refresh();
			history.setCaretPosition(history.getDocument().getLength());
		});
		check.addActionListener(event -> verifyFiles());
		refresh();
	}

	private static String label(String key) { return Messages.getString("TaskDiscussion." + key); }
	private static JPanel row(String key, javax.swing.JComponent component) {
		return row(key, component, component);
	}
	private static JPanel row(String key, javax.swing.JComponent component, javax.swing.JComponent target) {
		JPanel panel = new JPanel(new BorderLayout(6, 0));
		JLabel caption = new JLabel(label(key));
		caption.setLabelFor(target);
        // Reserve one compact, consistently aligned caption column rather than a separate row for
        // every label. At desktop scaling the remaining vertical space belongs to the transcript.
        int width = java.util.stream.Stream.of("author", "mentions", "text", "file")
                .mapToInt(k -> caption.getFontMetrics(caption.getFont()).stringWidth(label(k))).max().orElse(0);
        caption.setPreferredSize(new java.awt.Dimension(width, caption.getPreferredSize().height));
        panel.add(caption, BorderLayout.LINE_START);
		panel.add(component, BorderLayout.CENTER);
		return panel;
	}

	private void refresh() {
		var data = project.getWorkBoardData();
		var people = new HashMap<Long, String>();
		for (var person : TaskDiscussion.people(project)) people.put(person.id(), person.toString());
		var files = new HashMap<String, Attachment>();
		for (var a : data.attachments()) files.put(a.id(), a);
		var text = new StringBuilder();
		boolean hasAttachment = false;
		for (var comment : data.comments()) {
			if (comment.taskId() != task) continue;
			text.append(people.getOrDefault(comment.authorId(), label("unknown") + " (#" + comment.authorId() + ")"))
					.append(": ").append(comment.text()).append('\n');
			for (long id : comment.mentions()) text.append('@').append(people.getOrDefault(id,
					label("unknown") + " (#" + id + ")")).append('\n');
			for (String ref : comment.attachmentIds()) {
				Attachment a = files.get(ref);
				if (a == null) { text.append(label("missing")).append('\n'); continue; }
				hasAttachment = true;
				Boolean present = checked.get(a.path());
				text.append(a.path()).append(" [").append(label(present == null ? "unchecked"
						: present ? "found" : "missing")).append("]\n");
			}
			text.append('\n');
		}
		history.setText(text.isEmpty() ? label("empty") : text.toString());
		history.setCaretPosition(0);
		check.setEnabled(hasAttachment);
	}

	private void verifyFiles() {
		var data = project.getWorkBoardData();
		var refs = new java.util.HashSet<String>();
		for (var c : data.comments()) if (c.taskId() == task) refs.addAll(c.attachmentIds());
		var paths = data.attachments().stream().filter(a -> refs.contains(a.id())).map(Attachment::path).distinct().toList();
		String document = project.getFileName();
		check.setEnabled(false);
		new SwingWorker<Map<String, Boolean>, Void>() {
			@Override protected Map<String, Boolean> doInBackground() {
				var result = new HashMap<String, Boolean>();
				for (String path : paths) result.put(path, TaskDiscussion.hasLocalFile(document, path));
				return result;
			}
			@Override protected void done() {
				try { checked = get(); }
				catch (InterruptedException e) { Thread.currentThread().interrupt(); }
				catch (java.util.concurrent.ExecutionException e) { feedback.setText(label("missing")); }
				refresh();
			}
		}.execute();
	}
}
