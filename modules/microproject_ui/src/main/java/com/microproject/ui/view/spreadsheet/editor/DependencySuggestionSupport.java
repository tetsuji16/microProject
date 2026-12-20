/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.editor;

import java.awt.event.ActionEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.DefaultListModel;
import javax.swing.InputMap;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;

import com.microproject.configuration.Settings;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/**
 * Candidate list for the predecessor and successor cell editors. The user types a task name, ID or WBS
 * fragment for the item at the caret; a candidate that the user explicitly selects (arrow keys, then
 * Enter, or a click) replaces only that item's ID text in the editor. Nothing is written to the model
 * here: the next ordinary cell commit runs the existing parsing, validation and Undo path.
 */
public final class DependencySuggestionSupport {
	private static final String PROPERTY = "microproject.dependencySuggestions";
	private static final int MAX_CANDIDATES = 200;
	private static final String DIGITS = "[0-9.\\uFF10-\\uFF19\\uFF0E]+";
	private static final String TYPE = "(?:FS|SS|FF|SF)";
	private static final String LAG = "[+\\-\\u2212]\\s*\\d";
	/** An ID is a leading number that ends the item or is followed by whitespace, a link type or a lag ("12", "12FS+2d"). */
	private static final Pattern ID_QUERY = Pattern.compile("(?i)^" + DIGITS + "(?=$|\\s|" + TYPE + "(?![\\p{L}\\p{N}])|" + LAG + ")");
	private static final Pattern SUFFIX = Pattern.compile("(?i)" + TYPE + "(?:\\s*" + LAG + ".*)?$|" + LAG + ".*$");

	/** One selectable task; the label always shows ID, WBS and name so equal names stay distinguishable. */
	public record Candidate(long id, String wbs, String name) {
		public String label() {
			return id + "  " + (wbs == null ? "" : wbs) + "  " + (name == null ? "" : name);
		}
	}

	/** The part of the editor text that a candidate would replace. */
	record Range(int start, int end, String text) { }

	private final JTextField field;
	private Task owner;
	private boolean armed;
	private boolean inserting;
	private boolean pending;
	private boolean dismissed;
	private List<Candidate> candidates = List.of();
	private Range range;
	private int selected = -1;
	private JPopupMenu popup;
	private DefaultListModel<Candidate> listModel;
	private JList<Candidate> list;

	private DependencySuggestionSupport(JTextField field) {
		this.field = field;
		field.getDocument().addDocumentListener(new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent e) { changed(); }
			@Override public void removeUpdate(DocumentEvent e) { changed(); }
			@Override public void changedUpdate(DocumentEvent e) { }
		});
		field.addCaretListener(e -> { if (!candidates.isEmpty()) schedule(); });
		field.addInputMethodListener(new InputMethodListener() {
			@Override public void inputMethodTextChanged(InputMethodEvent event) { if (armed) schedule(); }
			@Override public void caretPositionChanged(InputMethodEvent event) { }
		});
		field.addHierarchyListener(e -> { if (!field.isShowing()) hidePopup(); });
		bindAction(KeyEvent.VK_DOWN, "dependency.next", () -> move(1));
		bindAction(KeyEvent.VK_UP, "dependency.previous", () -> move(-1));
		bindAction(KeyEvent.VK_ESCAPE, "dependency.close", this::dismiss);
	}

	/** Returns the suggestions attached to the field, creating them on first use. */
	public static DependencySuggestionSupport install(JTextField field) {
		if (field.getClientProperty(PROPERTY) instanceof DependencySuggestionSupport existing) return existing;
		var created = new DependencySuggestionSupport(field);
		field.putClientProperty(PROPERTY, created);
		return created;
	}

	public static DependencySuggestionSupport of(JTextField field) {
		return field.getClientProperty(PROPERTY) instanceof DependencySuggestionSupport support ? support : null;
	}

	/** Called when the editor opens on a cell: later text changes by the user drive the candidate list. */
	public void begin(Task rowTask) {
		reset();
		owner = rowTask;
		armed = rowTask != null;
	}

	/** Called when the editor commits or cancels. */
	public void end() {
		armed = false;
		owner = null;
		reset();
	}

	public boolean isOpen() { return !candidates.isEmpty(); }
	public List<Candidate> candidates() { return candidates; }
	public int selectedIndex() { return selected; }
	public boolean isPopupVisible() { return popup != null && popup.isVisible(); }

	// ---- candidate computation (pure and read-only) ----

	/** Finds the replaceable query for the item that contains the caret, or null when the caret is on a lag/type suffix. */
	static Range queryAt(String text, int caret) {
		return queryAt(text, caret, name -> false);
	}

	/**
	 * As {@link #queryAt(String, int)}. A name whose end looks like a link type or lag ("Kickoff", "Phase-2")
	 * stays whole while it still matches a task, so choosing it never turns its last letters into FF or a lag.
	 */
	static Range queryAt(String text, int caret, java.util.function.Predicate<String> matchesTask) {
		int length = text.length();
		caret = Math.max(0, Math.min(caret, length));
		int start = 0;
		for (int i = caret - 1; i >= 0; i--)
			if (isSeparator(text.charAt(i))) { start = i + 1; break; }
		int end = length;
		for (int i = caret; i < length; i++)
			if (isSeparator(text.charAt(i))) { end = i; break; }
		while (start < end && Character.isWhitespace(text.charAt(start))) start++;
		String item = text.substring(start, end);
		if (item.isBlank()) return null;
		int queryEnd;
		Matcher id = ID_QUERY.matcher(item);
		if (id.find()) {
			queryEnd = start + id.end();
		} else {
			Matcher suffix = SUFFIX.matcher(item);
			queryEnd = suffix.find() && suffix.start() > 0 && !matchesTask.test(item.strip()) ? start + suffix.start() : end;
		}
		while (queryEnd > start && Character.isWhitespace(text.charAt(queryEnd - 1))) queryEnd--;
		if (caret > queryEnd) return null;
		return new Range(start, queryEnd, text.substring(start, queryEnd));
	}

	private static boolean isSeparator(char c) {
		return c == ',' || c == ';' || c == '，' || c == '；' || Settings.LIST_SEPARATOR.indexOf(c) >= 0;
	}

	/** Same-document tasks whose ID, WBS or name contains the query, in outline order; the row's own task is excluded. */
	static List<Candidate> match(Task row, String query) {
		var result = new ArrayList<Candidate>();
		if (row == null || query == null || query.isBlank()) return result;
		Project project = row.getProject();
		if (project == null) return result;
		String needle = fold(query);
		Iterator<Task> tasks = project.getTaskOutlineIterator();
		while (tasks.hasNext() && result.size() < MAX_CANDIDATES) {
			Task task = tasks.next();
			if (task == null || task == row || task.isExternal()) continue;
			String wbs = task.getWbs();
			String name = task.getName();
			if (fold(Long.toString(task.getId())).contains(needle) || fold(wbs).contains(needle) || fold(name).contains(needle))
				result.add(new Candidate(task.getId(), wbs, name));
		}
		return result;
	}

	private static String fold(String value) {
		if (value == null) return "";
		return java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
	}

	// ---- editor interaction ----

	private void changed() {
		if (!armed || inserting) return;
		dismissed = false;
		schedule();
	}

	private void schedule() {
		if (pending) return;
		pending = true;
		SwingUtilities.invokeLater(() -> {
			pending = false;
			refresh();
		});
	}

	/** Recomputes the candidates for the item at the caret. An IME composition in progress never opens the list. */
	public void refresh() {
		if (!armed || dismissed || inserting || ImeTextInputSupport.isCompositionActive(field)) {
			clearCandidates();
			return;
		}
		Range query = queryAt(field.getText(), field.getCaretPosition(), name -> !match(owner, name).isEmpty());
		List<Candidate> found = query == null ? List.of() : match(owner, query.text());
		if (found.isEmpty()) {
			clearCandidates();
			return;
		}
		range = query;
		candidates = found;
		selected = -1;
		showPopup();
	}

	private void clearCandidates() {
		candidates = List.of();
		range = null;
		selected = -1;
		hidePopup();
	}

	private void reset() {
		dismissed = false;
		pending = false;
		clearCandidates();
	}

	private void move(int delta) {
		int count = candidates.size();
		if (count == 0) return;
		selected = selected < 0 ? (delta > 0 ? 0 : count - 1) : Math.floorMod(selected + delta, count);
		if (list != null) {
			list.setSelectedIndex(selected);
			list.ensureIndexIsVisible(selected);
		}
	}

	private void dismiss() {
		dismissed = true;
		clearCandidates();
	}

	/**
	 * Enter applies only an explicitly selected candidate; the cell editor's own Enter commit runs otherwise.
	 * Returns whether a candidate was applied (and so the Enter is used up).
	 */
	public static boolean acceptSelection(JTextField field) {
		var support = of(field);
		return support != null && support.acceptSelected();
	}

	private boolean acceptSelected() {
		if (selected < 0 || selected >= candidates.size() || range == null || ImeTextInputSupport.isCompositionActive(field))
			return false;
		apply(candidates.get(selected));
		return true;
	}

	private void apply(Candidate candidate) {
		Range target = range;
		if (target == null) return;
		String id = Long.toString(candidate.id());
		inserting = true;
		try {
			var document = field.getDocument();
			int end = Math.min(target.end(), document.getLength());
			document.remove(target.start(), end - target.start());
			document.insertString(target.start(), id, null);
			field.setCaretPosition(target.start() + id.length());
		} catch (BadLocationException e) {
			throw new IllegalStateException(e);
		} finally {
			inserting = false;
		}
		dismissed = true;
		clearCandidates();
	}

	// ---- popup ----

	private void showPopup() {
		if (!field.isShowing()) return;
		if (popup == null) {
			listModel = new DefaultListModel<>();
			list = new JList<>(listModel);
			list.setFocusable(false);
			list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
			list.setCellRenderer((l, value, index, isSelected, hasFocus) -> {
				var label = new JLabel(value.label());
				label.setOpaque(true);
				label.setBackground(isSelected ? l.getSelectionBackground() : l.getBackground());
				label.setForeground(isSelected ? l.getSelectionForeground() : l.getForeground());
				return label;
			});
			list.addMouseListener(new MouseAdapter() {
				@Override public void mouseReleased(MouseEvent e) {
					int index = list.locationToIndex(e.getPoint());
					if (index >= 0 && index < candidates.size() && list.getCellBounds(index, index).contains(e.getPoint())
							&& !ImeTextInputSupport.isCompositionActive(field)) {
						selected = index;
						apply(candidates.get(index));
					}
				}
			});
			var scroll = new JScrollPane(list);
			scroll.setFocusable(false);
			scroll.getVerticalScrollBar().setFocusable(false);
			popup = new JPopupMenu();
			popup.setFocusable(false);
			popup.add(scroll);
		}
		listModel.clear();
		candidates.forEach(listModel::addElement);
		list.setVisibleRowCount(Math.min(8, candidates.size()));
		list.clearSelection();
		popup.pack();
		if (popup.isVisible()) popup.setVisible(false);
		popup.show(field, 0, field.getHeight());
	}

	private void hidePopup() {
		if (popup != null && popup.isVisible()) popup.setVisible(false);
	}

	// ---- key bindings ----

	/** Routes a key through the list when it is open, and otherwise to whatever the editor did before. */
	private void bind(int keyCode, String name, java.util.function.BooleanSupplier handler) {
		KeyStroke stroke = KeyStroke.getKeyStroke(keyCode, 0);
		InputMap inputs = field.getInputMap(JTextField.WHEN_FOCUSED);
		ActionMap actions = field.getActionMap();
		Object previousKey = inputs.get(stroke);
		Action previous = previousKey == null ? null : actions.get(previousKey);
		inputs.put(stroke, name);
		actions.put(name, new AbstractAction() {
			@Override public boolean isEnabled() {
				return isOpen() || (previous != null && previous.isEnabled());
			}
			@Override public void actionPerformed(ActionEvent e) {
				if (isOpen() && handler.getAsBoolean()) return;
				if (previous != null) previous.actionPerformed(new ActionEvent(field, e.getID(), e.getActionCommand(), e.getWhen(), e.getModifiers()));
			}
		});
	}

	private void bindAction(int keyCode, String name, Runnable handler) {
		bind(keyCode, name, () -> { handler.run(); return true; });
	}

}
