/*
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
 */
package com.microproject.ui.menu;

import com.microproject.preference.GlobalPreferences;
import com.microproject.preference.GlobalPreferences.ScreenTipStyle;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.util.MarkupEscape;
import java.awt.Font;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.KeyStroke;
import javax.swing.UIManager;

/**
 * Derives the shortcut text shown in screen tips from the registered key
 * bindings. Only the names of keys such as the arrows are translated: which key is
 * displayed is always decided by what the document root pane dispatches.
 */
public final class ShortcutHints {
	private static final int ALT_SHIFT = InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK;
	/**
	 * Keys Microsoft documents for Project where the application also binds a shorter key of its own.
	 * The documented key is the one worth learning, so it is advertised first.
	 */
	private static final Set<KeyStroke> DOCUMENTED = Set.of(
		KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, ALT_SHIFT),
		KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, ALT_SHIFT),
		KeyStroke.getKeyStroke(KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
		KeyStroke.getKeyStroke(KeyEvent.VK_A, InputEvent.META_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
	/** Descriptions never get wider than this, in pixels. */
	private static final int DESCRIPTION_WIDTH = 280;
	/** Room for a word that does not fit at the end of a line. */
	private static final int LINE_SLACK = 30;
	private static final Comparator<KeyStroke> SIMPLEST_FIRST = Comparator
		.comparing((KeyStroke key) -> !isDocumented(key))
		.thenComparingInt(key -> Integer.bitCount(modifiers(key)))
		.thenComparing(key -> key.getKeyCode() >= KeyEvent.VK_MULTIPLY && key.getKeyCode() <= KeyEvent.VK_DIVIDE)
		.thenComparingInt(key -> describe(key).length())
		.thenComparing(ShortcutHints::describe);

	private static final String TIP_PROPERTY = "MicroProject.screenTip";
	/** Controls whose tips follow the ScreenTip style; weak, so a closed window is not kept. EDT only. */
	private static final WeakHashMap<JComponent, Boolean> BOUND = new WeakHashMap<>();

	private ShortcutHints() {
	}

	/** Gives {@code control} a tip that is rebuilt whenever the ScreenTip style changes. */
	public static void bind(JComponent control, Supplier<String> tip) {
		boolean first = control.getClientProperty(TIP_PROPERTY) == null;
		control.putClientProperty(TIP_PROPERTY, tip);
		BOUND.put(control, Boolean.TRUE);
		if (first) {
			// A command Action can push its description onto the control later.
			control.addPropertyChangeListener(JComponent.TOOL_TIP_TEXT_KEY, event -> {
				if (event.getNewValue() != null && GlobalPreferences.screenTipStyle() == ScreenTipStyle.NONE)
					((JComponent) event.getSource()).setToolTipText(null);
			});
		}
		control.setToolTipText(tip.get());
	}

	/** A tip that is only a label: shown as it is, unless ScreenTips are off. */
	public static String labelTip(String label) {
		return GlobalPreferences.screenTipStyle() == ScreenTipStyle.NONE ? null : label;
	}

	/** Rebuilds the tips of every bound control, in all windows and in popups not currently shown. */
	public static void refreshScreenTips() {
		for (JComponent control : new ArrayList<>(BOUND.keySet())) {
			if (control.getClientProperty(TIP_PROPERTY) instanceof Supplier<?> tip)
				control.setToolTipText((String) tip.get());
		}
	}

	/**
	 * Returns the shortcut to advertise for {@code actionId}. A command can own
	 * several keys (for example F5 and Ctrl+G for Go To); a key Microsoft documents
	 * wins over an extra one, then the fewest modifiers and the shortest label win, so the choice does not depend
	 * on registration or map iteration order.
	 */
	public static KeyStroke primary(InputMap shortcuts, String actionId) {
		return primary(shortcuts, actionId, UnaryOperator.identity());
	}

	/**
	 * As {@link #primary(InputMap, String)}, comparing each binding after
	 * {@code resolver} maps it to the same action key space as {@code actionId}.
	 * The root pane binds action constants ({@code MoveTaskUp}) while a ribbon
	 * command names the handler ({@code MoveTaskUpAction}); both resolve through
	 * the menu definitions.
	 */
	public static KeyStroke primary(InputMap shortcuts, String actionId, UnaryOperator<String> resolver) {
		if (shortcuts == null || actionId == null)
			return null;
		KeyStroke[] keys = shortcuts.keys();
		if (keys == null)
			return null;
		KeyStroke best = null;
		for (KeyStroke key : keys) {
			if (shortcuts.get(key) instanceof String binding && actionId.equals(resolver.apply(binding))
				&& (best == null || SIMPLEST_FIRST.compare(key, best) < 0))
				best = key;
		}
		return best;
	}

	private static boolean isDocumented(KeyStroke key) {
		KeyStroke plain = KeyStroke.getKeyStroke(key.getKeyCode(), modifiers(key));
		// Showing subtasks is Alt+Shift+= on the key that also types "+". On a Japanese keyboard that key is ";",
		// and "=" is typed with Shift on the "-" key, which hides subtasks instead.
		int expand = isJapanese() ? KeyEvent.VK_SEMICOLON : KeyEvent.VK_EQUALS;
		return DOCUMENTED.contains(plain) || plain.equals(KeyStroke.getKeyStroke(expand, ALT_SHIFT));
	}

	private static boolean isJapanese() {
		return "ja".equals(Locale.getDefault().getLanguage());
	}

	/** Formats a key the way Office screen tips do, for example {@code Ctrl+Shift+F5}, in the language of the user interface. */
	public static String describe(KeyStroke key) {
		StringBuilder text = new StringBuilder();
		int modifiers = modifiers(key);
		if ((modifiers & InputEvent.CTRL_DOWN_MASK) != 0)
			text.append("Ctrl+");
		if ((modifiers & InputEvent.META_DOWN_MASK) != 0)
			text.append("Cmd+");
		if ((modifiers & InputEvent.ALT_DOWN_MASK) != 0)
			text.append("Alt+");
		if ((modifiers & InputEvent.SHIFT_DOWN_MASK) != 0)
			text.append("Shift+");
		return text.append(keyName(key.getKeyCode(), (modifiers & InputEvent.SHIFT_DOWN_MASK) != 0)).toString();
	}

	/**
	 * The screen tip of a command from its {@code .text} and {@code .tooltip} resources. A command whose caption
	 * says too little outside its group declares {@code .screenTip}: {@code tooltip} makes the tooltip the name,
	 * {@code name} leaves out a tooltip that only rewords the name.
	 */
	public static String commandTip(UnaryOperator<String> strings, String commandId, KeyStroke key) {
		String name = strings.apply(commandId + ".text");
		String description = strings.apply(commandId + ".tooltip");
		String form = strings.apply(commandId + ".screenTip");
		if ("tooltip".equals(form) && description != null) {
			name = description;
			description = null;
		} else if ("name".equals(form) && name != null) {
			description = null;
		}
		return screenTip(name == null && description == null ? commandId : name, key, description);
	}

	/**
	 * The screen tip as HTML: the bold name followed by the shortcut in parentheses, then the
	 * description. Missing parts are left out, and so is a description that only repeats the name.
	 * The key is as bold as the name so that it is noticed. The ScreenTip style is decided here: it can
	 * leave out the description, or suppress the tip.
	 */
	public static String screenTip(String name, KeyStroke key, String description) {
		String title = trimmed(name);
		ScreenTipStyle style = GlobalPreferences.screenTipStyle();
		String detail = style == ScreenTipStyle.DESCRIPTION ? trimmed(description) : null;
		if (style == ScreenTipStyle.NONE || title == null && detail == null)
			return null;
		if (title == null)
			return "<html>" + paragraph(detail, "", 0) + "</html>";
		String heading = title + (key == null ? "" : " (" + describe(key) + ")");
		return "<html><b>" + MarkupEscape.escapeHtml(heading) + "</b>" + (detail == null || detail.equals(title) ? ""
			: paragraph(detail, "margin-top:4px;", textWidth(heading, Font.BOLD))) + "</html>";
	}

	/** Captions end in "..." or ":" for the sake of the control they label; a screen tip needs neither. */
	private static String trimmed(String text) {
		if (text == null) return null;
		String result = text.strip().replaceFirst("(\\.\\.\\.|\u2026|:|\uff1a)$", "").strip();
		return result.isEmpty() ? null : result;
	}

	/**
	 * Only a long text gets a width: the HTML view would stretch a short one to it. The lines of a long
	 * text are about equally long, which keeps the tip small and leaves no single word on the last line.
	 */
	private static String paragraph(String text, String style, int headingWidth) {
		int length = textWidth(text, Font.PLAIN);
		boolean wrap = length > DESCRIPTION_WIDTH;
		if (style.isEmpty() && !wrap)
			return MarkupEscape.escapeHtml(text);
		int lines = (length + DESCRIPTION_WIDTH - 1) / DESCRIPTION_WIDTH;
		int width = wrap ? Math.min(DESCRIPTION_WIDTH, Math.max(headingWidth, length / lines + LINE_SLACK)) : 0;
		return "<div style='" + style + (wrap ? "width:" + width : "") + "'>" + MarkupEscape.escapeHtml(text) + "</div>";
	}

	private static int textWidth(String text, int style) {
		Font font = UIManager.getFont("ToolTip.font");
		return font == null ? 0 : new JLabel().getFontMetrics(font.deriveFont(style)).stringWidth(text);
	}

	private static int modifiers(KeyStroke key) {
		return key.getModifiers() & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK
			| InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
	}

	/** Key names from the application's own texts; {@link KeyEvent#getKeyText(int)} is translated by the JDK. */
	private static String keyName(int keyCode, boolean shift) {
		if (keyCode >= KeyEvent.VK_A && keyCode <= KeyEvent.VK_Z || keyCode >= KeyEvent.VK_0 && keyCode <= KeyEvent.VK_9)
			return String.valueOf((char) keyCode);
		if (keyCode >= KeyEvent.VK_F1 && keyCode <= KeyEvent.VK_F12)
			return "F" + (keyCode - KeyEvent.VK_F1 + 1);
		return switch (keyCode) {
			case KeyEvent.VK_LEFT -> text("left");
			case KeyEvent.VK_RIGHT -> text("right");
			case KeyEvent.VK_UP -> text("up");
			case KeyEvent.VK_DOWN -> text("down");
			case KeyEvent.VK_ADD -> text("keypad") + " +";
			case KeyEvent.VK_SUBTRACT -> text("keypad") + " -";
			case KeyEvent.VK_DIVIDE -> text("keypad") + " /";
			case KeyEvent.VK_MULTIPLY -> text("keypad") + " *";
			case KeyEvent.VK_MINUS -> text("hyphen");
			case KeyEvent.VK_PLUS -> text("plus");
			case KeyEvent.VK_COMMA -> text("comma");
			case KeyEvent.VK_PERIOD -> text("period");
			case KeyEvent.VK_SPACE -> text("space");
			case KeyEvent.VK_EQUALS -> "=";
			case KeyEvent.VK_SEMICOLON -> shift && isJapanese() ? text("plus") : ";";
			case KeyEvent.VK_SLASH -> "/";
			case KeyEvent.VK_DELETE -> "Delete";
			case KeyEvent.VK_INSERT -> "Insert";
			case KeyEvent.VK_ESCAPE -> "Esc";
			case KeyEvent.VK_ENTER -> "Enter";
			case KeyEvent.VK_TAB -> "Tab";
			case KeyEvent.VK_BACK_SPACE -> "Backspace";
			case KeyEvent.VK_HOME -> "Home";
			case KeyEvent.VK_END -> "End";
			case KeyEvent.VK_PAGE_UP -> "Page Up";
			case KeyEvent.VK_PAGE_DOWN -> "Page Down";
			default -> KeyEvent.getKeyText(keyCode);
		};
	}

	private static String text(String key) {
		return UsabilityStrings.text("shortcut.key." + key);
	}
}
