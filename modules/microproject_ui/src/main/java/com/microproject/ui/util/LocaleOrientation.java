/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.ComponentOrientation;
import java.awt.Container;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.ContainerListener;
import java.awt.event.HierarchyEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.Locale;

import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JMenu;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/**
 * Lays component trees out in the writing direction of the display language. A component marked with
 * {@link #keepLeftToRight} stays left to right with everything below it: time axes, network flows,
 * spreadsheets with left-to-right hit testing, file paths and URLs.
 *
 * <p>In a right-to-left language a text field whose content has a digit but no right-to-left letter (a signed
 * duration, lag, amount, date or time) is laid out left to right at the right edge, so that signs and date
 * parts keep their order; empty fields and fields with Arabic-script words stay right to left.
 */
public final class LocaleOrientation {
	/** Client property of the opt-out marker. */
	public static final String LEFT_TO_RIGHT_PROPERTY = "microproject.leftToRight";

	private static final String TEXT_LISTENER_PROPERTY = "microproject.orientationTextListener";
	private static final String FOLLOWED_PROPERTY = "microproject.orientationFollowed";
	private static final String ALIGNMENT_PROPERTY = "microproject.alignmentBeforeNumber";
	private static final String SPLIT_PROPERTY = "microproject.mirroredSplit";
	private static boolean followingOptionPanes;

	private static final ContainerListener FOLLOWER = new ContainerAdapter() {
		@Override public void componentAdded(ContainerEvent event) {
			Component added = event.getChild();
			install(added);
			// A scroll pane takes the direction of its view, which can arrive after the pane itself.
			apply(event.getContainer() instanceof JViewport viewport && viewport.getParent() instanceof JScrollPane scroll
				&& keepsLeftToRight(added) ? scroll : added);
		}
	};

	private LocaleOrientation() {
	}

	/** The direction of the locale the user interface text is read from. */
	public static ComponentOrientation current() {
		return ComponentOrientation.getOrientation(Locale.getDefault());
	}

	public static void keepLeftToRight(JComponent component) {
		component.putClientProperty(LEFT_TO_RIGHT_PROPERTY, Boolean.TRUE);
	}

	/** Gives the tree its direction now. */
	public static void apply(Component root) {
		boolean leftToRight = current().isLeftToRight() || keepsLeftToRight(root);
		for (Container parent = root.getParent(); !leftToRight && parent != null; parent = parent.getParent())
			leftToRight = keepsLeftToRight(parent);
		apply(root, leftToRight);
	}

	/** Every {@link JOptionPane} takes the direction as it is put into its dialog, however it was opened. */
	static synchronized void followOptionPanes() {
		if (followingOptionPanes) return;
		followingOptionPanes = true;
		Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
			if (event instanceof HierarchyEvent change && change.getSource() instanceof JOptionPane pane
					&& change.getChanged() == pane && (change.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0
					&& pane.getParent() != null) {
				Window window = SwingUtilities.getWindowAncestor(pane);
				follow(window instanceof JDialog dialog ? dialog : pane);
			}
		}, AWTEvent.HIERARCHY_EVENT_MASK);
	}

	/** {@link #apply Applies} the direction and keeps applying it to components that are added later. */
	public static void follow(Component root) {
		install(root);
		apply(root);
	}

	/** Ends {@link #follow} and returns the tree to left to right, for content that leaves its dialog. */
	public static void release(Component root) {
		if (root instanceof Container container) {
			container.removeContainerListener(FOLLOWER);
			for (Component child : children(container)) release(child);
		}
		if (root instanceof JTextField field) {
			field.putClientProperty(FOLLOWED_PROPERTY, null);
			alignNumber(field, false);
		}
		if (root instanceof JSplitPane split) mirrorDivider(split, false);
		orient(root, ComponentOrientation.LEFT_TO_RIGHT);
	}

	/** For popups outside the component tree: takes the direction each time it opens. */
	public static void followPopup(JPopupMenu popup) {
		popup.addPopupMenuListener(new PopupMenuListener() {
			@Override public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
				apply(popup);
			}
			@Override public void popupMenuWillBecomeInvisible(PopupMenuEvent event) { }
			@Override public void popupMenuCanceled(PopupMenuEvent event) { }
		});
	}

	private static void install(Component root) {
		if (root instanceof JTextField field) followText(field);
		if (!(root instanceof Container container)) return;
		// Cell renderers pass through a CellRendererPane, so tables, lists and headers are covered here too.
		if (!java.util.Arrays.asList(container.getContainerListeners()).contains(FOLLOWER))
			container.addContainerListener(FOLLOWER);
		for (Component child : children(container)) install(child);
	}

	private static void apply(Component component, boolean leftToRight) {
		boolean own = leftToRight || keepsLeftToRight(component);
		boolean number = false;
		if (component instanceof JTextField field) {
			number = !own && !current().isLeftToRight() && isLeftToRightValue(field.getText());
			alignNumber(field, number);
		}
		orient(component, own || number ? ComponentOrientation.LEFT_TO_RIGHT : current());
		if (component instanceof JSplitPane split) mirrorDivider(split, !own && !current().isLeftToRight());
		if (component instanceof Container container)
			for (Component child : children(container)) apply(child, own);
	}

	private static void followText(JTextField field) {
		field.putClientProperty(FOLLOWED_PROPERTY, Boolean.TRUE);
		if (field.getClientProperty(TEXT_LISTENER_PROPERTY) != null) return;
		DocumentListener listener = new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent event) { changed(); }
			@Override public void removeUpdate(DocumentEvent event) { changed(); }
			@Override public void changedUpdate(DocumentEvent event) { }
			// Not while the document is still notifying its views.
			private void changed() {
				if (current().isLeftToRight()) return;
				SwingUtilities.invokeLater(() -> {
					if (field.getClientProperty(FOLLOWED_PROPERTY) != null) apply(field);
				});
			}
		};
		field.putClientProperty(TEXT_LISTENER_PROPERTY, listener);
		field.getDocument().addDocumentListener(listener);
	}

	private static boolean isLeftToRightValue(String text) {
		return text.codePoints().anyMatch(Character::isDigit) && text.codePoints().noneMatch(character -> {
			byte direction = Character.getDirectionality(character);
			return direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT
				|| direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC;
		});
	}

	// A number laid out left to right still sits at the start edge of its right-to-left form.
	private static void alignNumber(JTextField field, boolean number) {
		Object before = field.getClientProperty(ALIGNMENT_PROPERTY);
		if (number && before == null) {
			field.putClientProperty(ALIGNMENT_PROPERTY, field.getHorizontalAlignment());
			field.setHorizontalAlignment(JTextField.TRAILING);
		} else if (!number && before instanceof Integer alignment) {
			field.putClientProperty(ALIGNMENT_PROPERTY, null);
			field.setHorizontalAlignment(alignment);
		}
	}

	// A right-to-left JSplitPane swaps its sides but still counts the divider from the left edge.
	private static void mirrorDivider(JSplitPane split, boolean mirrored) {
		if (split.getOrientation() != JSplitPane.HORIZONTAL_SPLIT) return;
		SplitMirror mirror = (SplitMirror) split.getClientProperty(SPLIT_PROPERTY);
		if (mirrored && mirror == null) {
			mirror = new SplitMirror(split);
			split.putClientProperty(SPLIT_PROPERTY, mirror);
			split.addComponentListener(mirror);
			split.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, mirror);
			mirror.place();
		} else if (!mirrored && mirror != null) {
			split.putClientProperty(SPLIT_PROPERTY, null);
			split.removeComponentListener(mirror);
			split.removePropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, mirror);
			split.setDividerLocation(mirror.leading);
		}
	}

	/** Keeps the width of the leading side, which is on the right, where the code put it. */
	private static final class SplitMirror extends ComponentAdapter implements PropertyChangeListener {
		private final JSplitPane split;
		private int leading;
		private int placedWidth;
		private boolean placing;

		SplitMirror(JSplitPane split) {
			this.split = split;
			leading = split.getDividerLocation() > 0 || split.getLeftComponent() == null
				? split.getDividerLocation() : split.getLeftComponent().getPreferredSize().width;
		}

		@Override public void componentResized(ComponentEvent event) {
			place();
		}

		void place() {
			int width = split.getWidth();
			if (width <= 0) return;
			if (placedWidth > 0) leading += (int) Math.round(split.getResizeWeight() * (width - placedWidth));
			placedWidth = width;
			placing = true;
			split.setDividerLocation(Math.max(0, width - trailingChrome() - leading));
			placing = false;
		}

		private int trailingChrome() {
			return split.getDividerSize() + split.getInsets().right;
		}

		// A dragged divider.
		@Override public void propertyChange(PropertyChangeEvent event) {
			if (!placing && placedWidth > 0 && split.getWidth() == placedWidth)
				leading = placedWidth - trailingChrome() - split.getDividerLocation();
		}
	}

	// Left alone while the direction already matches, so left-to-right languages change nothing.
	private static void orient(Component component, ComponentOrientation orientation) {
		if (component.getComponentOrientation().isLeftToRight() != orientation.isLeftToRight())
			component.setComponentOrientation(orientation);
	}

	private static boolean keepsLeftToRight(Component component) {
		if (component instanceof JScrollPane scroll && scroll.getViewport() != null
				&& scroll.getViewport().getView() instanceof JComponent view && isMarked(view))
			return true;
		return component instanceof JComponent own && isMarked(own);
	}

	private static boolean isMarked(JComponent component) {
		return Boolean.TRUE.equals(component.getClientProperty(LEFT_TO_RIGHT_PROPERTY));
	}

	private static Component[] children(Container container) {
		return container instanceof JMenu menu ? menu.getMenuComponents() : container.getComponents();
	}
}
