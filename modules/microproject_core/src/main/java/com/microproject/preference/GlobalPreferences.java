/*******************************************************************************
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
 *******************************************************************************/
package com.microproject.preference;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Currency;
import java.util.Locale;
import java.util.TimeZone;
import java.util.prefs.Preferences;

import com.microproject.datatype.Money;
import com.microproject.document.ObjectEvent;
import com.microproject.document.ObjectEventManager;
import com.microproject.util.DateTime;
import com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat;
import com.microproject.options.EditOption;

public class GlobalPreferences {
	public static final String GANTT_BAR_TEXT_RESOURCE_NAMES = "Field.resourceNames";
	public static final String GANTT_BAR_TEXT_TASK_NAME = "Field.name";
	public static final String GANTT_BAR_TEXT_POSITION_AUTO = "auto";
	public static final String GANTT_BAR_TEXT_POSITION_RIGHT = "right";
	public static final String GANTT_BAR_TEXT_POSITION_LEFT = "left";
	private static final Preferences STORE = Preferences.userNodeForPackage(GlobalPreferences.class).node("ui");
	protected transient boolean showAllResources = true;
	private final String defaultUserName = System.getProperty("user.name", "");
	private String configuredUserName = STORE.get("userName", null);
	/** MS Project-compatible default: Gantt gridlines are hidden until enabled. */
	private boolean showRowLines = STORE.getBoolean("showRowLines", false);
	/** The Gantt chart follows the task selected in the table; a product option, off by default. */
	private static volatile boolean followSelectedTask = STORE.getBoolean("followSelectedTask", false);
	/** Task Inspector warning indicators in the task sheet; on by default like Microsoft Project. */
	private static volatile boolean showTaskWarnings = STORE.getBoolean("showTaskWarnings", true);
	/** Task Inspector suggestion indicators in the task sheet; off by default like Microsoft Project. */
	private static volatile boolean showTaskSuggestions = STORE.getBoolean("showTaskSuggestions", false);
	/** Task bar ScreenTips in the Gantt chart and the Calendar view; on by default like Microsoft Project. */
	private static volatile boolean showTaskBarTooltip = readTaskBarTooltip(STORE);
	/** Null keeps grid lines synchronized with the active UI theme. */
	private Integer gridLineColor = readColor("gridLineColor");
	/** Null keeps the MS Project-compatible palette default for ordinary task bars. */
	private Integer defaultGanttBarColor = readColor("defaultGanttBarColor");
	private String fontFamily = STORE.get("fontFamily", "");
	private int fontSize = clampFontSize(STORE.getInt("fontSize", 0));
	private String defaultGanttBarText = normalizeGanttBarText(
			STORE.get("defaultGanttBarText", GANTT_BAR_TEXT_RESOURCE_NAMES));
	private String defaultGanttBarTextPosition = normalizeGanttBarTextPosition(
			STORE.get("defaultGanttBarTextPosition", GANTT_BAR_TEXT_POSITION_AUTO));
	private boolean darkTheme = STORE.getBoolean("darkTheme", false);
	/** Empty patterns use the active Java locale's date and date-time formats. */
	private String datePattern = readDatePattern("datePattern");
	private String dateTimePattern = readDatePattern("dateTimePattern");
	private String currencyCode = readCurrencyCode();
	private String defaultMilestoneShape = readMilestoneShape();

	public boolean isShowProjectResourcesOnly() {
		return !showAllResources;
	}

	public void setShowProjectResourcesOnly(boolean showProjectResourcesOnly) {
		if (showProjectResourcesOnly == !showAllResources) return;
		this.showAllResources = !showProjectResourcesOnly;
		fireUpdateEvent(this, this);
	}
	
	private transient ObjectEventManager objectEventManager = new ObjectEventManager();
	/**
	 * @param listener
	 */
	public void addObjectListener(ObjectEvent.Listener listener) {
		objectEventManager.addListener(listener);
	}
	/**
	 * @param listener
	 */
	public void removeObjectListener(ObjectEvent.Listener listener) {
		objectEventManager.removeListener(listener);
	}	

	public ObjectEventManager getObjectEventManager() {
		return objectEventManager;
	}

	public void fireUpdateEvent(Object source, Object object) {
		objectEventManager.fireUpdateEvent(source,object);
	}

	public String getUserName() { return configuredUserName == null ? defaultUserName : configuredUserName; }

	/** The saved name (possibly empty), or null if the user has not set it. */
	public String getConfiguredUserName() { return configuredUserName; }

	public void setUserName(String value) {
		String normalized = value == null ? "" : value.trim();
		if (normalized.equals(getUserName())) return;
		configuredUserName = normalized;
		STORE.put("userName", normalized);
		fireUpdateEvent(this, this);
	}

	public boolean isShowRowLines() { return showRowLines; }
	public void setShowRowLines(boolean value) {
		if (showRowLines == value) return;
		showRowLines = value;
		STORE.putBoolean("showRowLines", value);
		fireUpdateEvent(this, this);
	}

	/** Static so cell renderers can read the persisted value without a preferences instance. */
	public static boolean isTaskWarningsShown() { return showTaskWarnings; }
	public static boolean isTaskSuggestionsShown() { return showTaskSuggestions; }
	/** Whether the Gantt chart moves to the task selected in the task table. */
	public static boolean isSelectedTaskFollowed() { return followSelectedTask; }
	public boolean isFollowSelectedTask() { return followSelectedTask; }
	public void setFollowSelectedTask(boolean value) {
		if (followSelectedTask == value) return;
		followSelectedTask = value;
		STORE.putBoolean("followSelectedTask", value);
	}
	public boolean isShowTaskWarnings() { return showTaskWarnings; }
	public void setShowTaskWarnings(boolean value) {
		if (showTaskWarnings == value) return;
		showTaskWarnings = value;
		STORE.putBoolean("showTaskWarnings", value);
		fireUpdateEvent(this, this);
	}

	public boolean isShowTaskSuggestions() { return showTaskSuggestions; }
	public void setShowTaskSuggestions(boolean value) {
		if (showTaskSuggestions == value) return;
		showTaskSuggestions = value;
		STORE.putBoolean("showTaskSuggestions", value);
		fireUpdateEvent(this, this);
	}

	/** Office's "ScreenTip style" choices for the ribbon and the Quick Access Toolbar. */
	public enum ScreenTipStyle { DESCRIPTION, NAME_ONLY, NONE }

	private static volatile ScreenTipStyle screenTipStyle = readScreenTipStyle(STORE);

	/** Static so every screen tip can read the current choice when it is built. */
	public static ScreenTipStyle screenTipStyle() { return screenTipStyle; }
	public ScreenTipStyle getScreenTipStyle() { return screenTipStyle; }
	public void setScreenTipStyle(ScreenTipStyle value) {
		if (value == null || screenTipStyle == value) return;
		screenTipStyle = value;
		STORE.put("screenTipStyle", value.name());
		fireUpdateEvent(this, this);
	}

	static ScreenTipStyle readScreenTipStyle(Preferences store) {
		String stored = store.get("screenTipStyle", ScreenTipStyle.DESCRIPTION.name());
		for (ScreenTipStyle style : ScreenTipStyle.values())
			if (style.name().equals(stored)) return style;
		return ScreenTipStyle.DESCRIPTION;
	}

	/** Static so the Gantt chart and the Calendar view can read the persisted value each time a tooltip is requested. */
	public static boolean isTaskBarTooltipShown() { return showTaskBarTooltip; }
	public boolean isShowTaskBarTooltip() { return showTaskBarTooltip; }
	public void setShowTaskBarTooltip(boolean value) {
		if (showTaskBarTooltip == value) return;
		showTaskBarTooltip = value;
		STORE.putBoolean("showTaskBarTooltip", value);
		// The first release stored the same choice under the Calendar-only key.
		STORE.remove("showCalendarBarTooltip");
		fireUpdateEvent(this, this);
	}

	/**
	 * Reads the ScreenTip choice. {@code showCalendarBarTooltip} is the key the first release used
	 * before the ScreenTip covered Gantt bars as well, so a user's existing choice survives the rename.
	 */
	static boolean readTaskBarTooltip(Preferences store) {
		return store.getBoolean("showTaskBarTooltip", store.getBoolean("showCalendarBarTooltip", true));
	}

	public Integer getGridLineColor() { return gridLineColor; }
	public void setGridLineColor(Integer value) {
		Integer normalized = value == null ? null : Integer.valueOf(value.intValue() & 0x00ffffff);
		if (java.util.Objects.equals(gridLineColor, normalized)) return;
		gridLineColor = normalized;
		if (normalized == null) STORE.remove("gridLineColor");
		else STORE.putInt("gridLineColor", normalized.intValue());
		fireUpdateEvent(this, this);
	}

	public Integer getDefaultGanttBarColor() { return defaultGanttBarColor; }
	public void setDefaultGanttBarColor(Integer value) {
		Integer normalized = value == null ? null : Integer.valueOf(value.intValue() & 0x00ffffff);
		if (java.util.Objects.equals(defaultGanttBarColor, normalized)) return;
		defaultGanttBarColor = normalized;
		if (normalized == null) STORE.remove("defaultGanttBarColor");
		else STORE.putInt("defaultGanttBarColor", normalized.intValue());
		fireUpdateEvent(this, this);
	}

	/** Empty family/zero size means use the platform theme default. */
	public String getFontFamily() { return fontFamily; }
	public void setFontFamily(String value) {
		String normalized = value == null ? "" : value.trim();
		if (normalized.equals(fontFamily)) return;
		fontFamily = normalized;
		STORE.put("fontFamily", normalized);
		fireUpdateEvent(this, this);
	}

	public int getFontSize() { return fontSize; }
	public void setFontSize(int value) {
		int normalized = clampFontSize(value);
		if (fontSize == normalized) return;
		fontSize = normalized;
		STORE.putInt("fontSize", normalized);
		fireUpdateEvent(this, this);
	}

	/** Whether the application should start with its dark UI theme. */
	public boolean isDarkTheme() { return darkTheme; }
	public void setDarkTheme(boolean value) {
		if (darkTheme == value) return;
		darkTheme = value;
		STORE.putBoolean("darkTheme", value);
		fireUpdateEvent(this, this);
	}

	/** Empty means use the date-only format supplied by the active locale. */
	public String getDatePattern() { return datePattern; }
	public void setDatePattern(String value) {
		String normalized = normalizeDatePattern(value);
		if (normalized.equals(datePattern)) return;
		datePattern = normalized;
		storeDatePattern("datePattern", normalized);
		fireUpdateEvent(this, this);
	}

	/** Empty means use the date-time format supplied by the active locale. */
	public String getDateTimePattern() { return dateTimePattern; }
	public void setDateTimePattern(String value) {
		String normalized = normalizeDatePattern(value);
		if (normalized.equals(dateTimePattern)) return;
		dateTimePattern = normalized;
		storeDatePattern("dateTimePattern", normalized);
		fireUpdateEvent(this, this);
	}

	/** Empty means use the currency associated with the active locale. */
	public String getCurrencyCode() { return currencyCode; }
	public void setCurrencyCode(String value) {
		String normalized = normalizeCurrencyCode(value);
		if (normalized.equals(currencyCode)) return;
		currencyCode = normalized;
		if (normalized.isEmpty()) STORE.remove("currencyCode");
		else STORE.put("currencyCode", normalized);
		fireUpdateEvent(this, this);
	}

	public static boolean isValidCurrencyCode(String value) {
		try {
			normalizeCurrencyCode(value);
			return true;
		} catch (IllegalArgumentException invalidCode) {
			return false;
		}
	}

	/** Null selects each Gantt bar style's automatic milestone shape. */
	public String getDefaultMilestoneShape() { return defaultMilestoneShape; }
	public void setDefaultMilestoneShape(String value) {
		String normalized = BarFormat.normalizeMilestoneShapeName(value);
		if (java.util.Objects.equals(normalized, defaultMilestoneShape)) return;
		defaultMilestoneShape = normalized;
		if (normalized == null) STORE.remove("defaultMilestoneShape");
		else STORE.put("defaultMilestoneShape", normalized);
		fireUpdateEvent(this, this);
	}

	/** Applies the selected locale, translated labels and user formats before constructing the UI. */
	public void applyLocalePreferences() {
		ConfigurationFile.applyLocaleChoice();
		// App bundles follow the overall process locale; native controls may have
		// independent DISPLAY and FORMAT category defaults.
		com.microproject.i18n.Messages.reset();
		applyFormatPreferences();
	}

	/** Applies user date patterns after the application locale has been selected. */
	public void applyFormatPreferences() {
		EditOption options = EditOption.getInstance();
		options.setDateFormat((SimpleDateFormat) dateDisplayFormat(true, dateTimePattern));
		options.setShortDateFormat(dateDisplayFormat(false, datePattern));
		Money.setPreferredCurrencyCode(currencyCode);
	}

	/** Shared date presentation format for the application and its Preferences preview. */
	public static DateFormat dateDisplayFormat(boolean withTime, String pattern) {
		Locale formatLocale = Locale.getDefault(Locale.Category.FORMAT);
		DateFormat formatter;
		if (!pattern.isEmpty()) {
			formatter = new SimpleDateFormat(pattern, formatLocale);
		} else if (withTime) {
			formatter = DateTime.withPlainSpaces(DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, formatLocale));
		} else {
			formatter = DateFormat.getDateInstance(DateFormat.SHORT, formatLocale);
		}
		// Display project-clock values in GMT; the configured process clock zone is independent.
		formatter.setTimeZone(TimeZone.getTimeZone("GMT"));
		return formatter;
	}

	/** Default annotation for newly opened Gantt views; saved view settings still take precedence. */
	public String getDefaultGanttBarText() { return defaultGanttBarText; }
	public void setDefaultGanttBarText(String value) {
		String normalized = normalizeGanttBarText(value);
		if (normalized.equals(defaultGanttBarText)) return;
		defaultGanttBarText = normalized;
		STORE.put("defaultGanttBarText", normalized);
		fireUpdateEvent(this, this);
	}

	/** Default label position for newly opened Gantt views. */
	public String getDefaultGanttBarTextPosition() { return defaultGanttBarTextPosition; }
	public void setDefaultGanttBarTextPosition(String value) {
		String normalized = normalizeGanttBarTextPosition(value);
		if (normalized.equals(defaultGanttBarTextPosition)) return;
		defaultGanttBarTextPosition = normalized;
		STORE.put("defaultGanttBarTextPosition", normalized);
		fireUpdateEvent(this, this);
	}

	private static int clampFontSize(int value) { return value <= 0 ? 0 : Math.max(8, Math.min(32, value)); }
	private static String normalizeGanttBarText(String value) {
		return GANTT_BAR_TEXT_TASK_NAME.equals(value) ? GANTT_BAR_TEXT_TASK_NAME : GANTT_BAR_TEXT_RESOURCE_NAMES;
	}
	private static String normalizeGanttBarTextPosition(String value) {
		if (GANTT_BAR_TEXT_POSITION_LEFT.equals(value) || GANTT_BAR_TEXT_POSITION_RIGHT.equals(value))
			return value;
		return GANTT_BAR_TEXT_POSITION_AUTO;
	}
	private static Integer readColor(String key) {
		int value = STORE.getInt(key, -1);
		return value < 0 ? null : Integer.valueOf(value & 0x00ffffff);
	}
	private static String readDatePattern(String key) {
		String value = STORE.get(key, "").trim();
		return isValidDatePattern(value) ? value : "";
	}
	private static String normalizeDatePattern(String value) {
		String normalized = value == null ? "" : value.trim();
		if (!isValidDatePattern(normalized)) throw new IllegalArgumentException("Invalid date format pattern");
		return normalized;
	}
	public static boolean isValidDatePattern(String value) {
		if (value == null || value.isBlank()) return true;
		try {
			new SimpleDateFormat(value.trim(), Locale.ROOT);
			return true;
		} catch (IllegalArgumentException invalidPattern) {
			return false;
		}
	}
	private static void storeDatePattern(String key, String value) {
		if (value.isEmpty()) STORE.remove(key);
		else STORE.put(key, value);
	}
	private static String normalizeCurrencyCode(String value) {
		String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
		if (normalized.isEmpty()) return "";
		try {
			Currency.getInstance(normalized);
			return normalized;
		} catch (IllegalArgumentException invalidCode) {
			throw new IllegalArgumentException("Invalid ISO 4217 currency code", invalidCode);
		}
	}
	private static String readCurrencyCode() {
		try {
			return normalizeCurrencyCode(STORE.get("currencyCode", ""));
		} catch (IllegalArgumentException invalidCode) {
			STORE.remove("currencyCode");
			return "";
		}
	}
	private static String readMilestoneShape() {
		return BarFormat.normalizeMilestoneShapeName(STORE.get("defaultMilestoneShape", null));
	}

	/** Check GitHub Releases at startup for a newer version (#338 plan D). */
	public boolean isCheckForUpdates() { return STORE.getBoolean("checkForUpdates", true); }
	public void setCheckForUpdates(boolean value) {
		if (isCheckForUpdates() == value) return;
		STORE.putBoolean("checkForUpdates", value);
		fireUpdateEvent(this, this);
	}

}
