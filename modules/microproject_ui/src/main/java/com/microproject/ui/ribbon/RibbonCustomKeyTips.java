/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

import com.microproject.ribbon.SwingRibbonModel.RibbonBand;
import com.microproject.ribbon.SwingRibbonModel.RibbonButton;

/** Resolves custom command placements against the KeyTip namespace of one tab. */
final class RibbonCustomKeyTips {
	private static final Logger LOGGER = Logger.getLogger(RibbonCustomKeyTips.class.getName());
	private static final String LEADS = "YZJKQXABCDEFGHILMNOPRSTUVW0123456789";
	private static final String TRAILS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

	private record Placement(String groupId, RibbonButton button) { }

	private RibbonCustomKeyTips() { }

	/** Prefixes are ambiguous as well as exact matches, ignoring case. */
	static boolean conflicts(String first, String second) {
		String a = first.toUpperCase(Locale.ROOT);
		String b = second.toUpperCase(Locale.ROOT);
		return a.startsWith(b) || b.startsWith(a);
	}

	static boolean conflicts(Set<String> used, String tip) {
		return used.stream().anyMatch(old -> conflicts(old, tip));
	}

	static List<RibbonBand> resolve(String tabId, List<RibbonBand> defaults, List<RibbonBand> custom) {
		return resolve(tabId, defaults, custom, fallbackCandidates());
	}

	/** @param candidates the fallback keys in order of preference; one pass serves every placement of the tab */
	static List<RibbonBand> resolve(String tabId, List<RibbonBand> defaults, List<RibbonBand> custom,
			Iterator<String> candidates) {
		Set<String> used = new HashSet<>();
		for (RibbonBand band : defaults) {
			for (RibbonButton button : band.getButtons()) {
				if (button.getKeyTip() != null) used.add(button.getKeyTip().toUpperCase(Locale.ROOT));
			}
		}
		// A saved group's identity and canonical command ID survive renames and reordering.
		// Reserve every compatible original key before considering a fallback for a collision.
		List<Placement> placements = new ArrayList<>();
		for (RibbonBand band : custom) {
			for (RibbonButton button : band.getButtons()) {
				if (button.getKeyTip() != null) placements.add(new Placement(band.getId(), button));
			}
		}
		placements.sort(Comparator.comparing((Placement p) -> p.button().getId()).thenComparing(Placement::groupId));
		Map<Placement, String> assigned = new HashMap<>();
		for (Placement placement : placements) {
			String tip = placement.button().getKeyTip();
			if (!conflicts(used, tip)) {
				assigned.put(placement, tip);
				used.add(tip.toUpperCase(Locale.ROOT));
			}
		}
		for (Placement placement : placements) {
			if (assigned.containsKey(placement)) continue;
			String tip = nextFree(candidates, used);
			assigned.put(placement, tip);
			if (tip != null) {
				used.add(tip);
			} else {
				// A pathological customization can exhaust the one/two-character namespace.
				// Keep the command visible and clickable rather than discard the entire customization.
				LOGGER.warning(() -> "No non-conflicting KeyTip for " + tabId + "/" + placement.groupId()
					+ "/" + placement.button().getId());
			}
		}
		List<RibbonBand> result = new ArrayList<>(custom.size());
		for (RibbonBand band : custom) {
			List<RibbonButton> buttons = new ArrayList<>();
			for (RibbonButton button : band.getButtons()) {
				// Unassigned canonical commands remain unassigned; adding new defaults is a separate concern.
				String tip = assigned.get(new Placement(band.getId(), button));
				buttons.add(java.util.Objects.equals(tip, button.getKeyTip()) ? button
					: button.withControl(button.getControlKind(), button.getItemIds(), tip));
			}
			result.add(new RibbonBand(band.getId(), band.getTitle(), buttons));
		}
		return result;
	}

	/** Used keys are never released while a tab is resolved, so a candidate that was passed over stays unavailable. */
	private static String nextFree(Iterator<String> candidates, Set<String> used) {
		while (candidates.hasNext()) {
			String tip = candidates.next();
			if (!conflicts(used, tip)) return tip;
		}
		return null;
	}

	static Iterator<String> fallbackCandidates() {
		return LEADS.chars().boxed()
			.flatMap(lead -> TRAILS.chars().mapToObj(trail -> new String(new char[] {(char) lead.intValue(), (char) trail})))
			.iterator();
	}
}
