# Issue #413: alternative calendar display

## Where to see it / 表示場所

Open **File → Options → Display → Secondary calendar**. Choose **System regional settings** (default), **Gregorian only**, **Japanese (era years)**, **Islamic (Umm al-Qura)**, **Republic of China (Minguo)**, **Thai Buddhist**, or **Chinese lunisolar**, then **Apply**. Cancel makes no change. This setting belongs to the current user, not the project.

**ファイル → オプション → 表示 → 併記する暦** で選択し、**適用**します。通常の日本語環境だからといって和暦が自動的に選ばれるわけではありません。確実に和暦で表示したい場合は「和暦（元号）」を選択します。日本語表示を維持したまま他の暦も選べます。

- The Calendar view and Change Working Time show a Gregorian month and day with the chosen calendar alongside. The smaller day belongs to the same Gregorian cell. The alternate month label describes **the first day of the Gregorian month**, even when the alternate month changes during the grid.
- The Gantt timescale supplements month labels and numeric day labels (equal day numbers are not repeated); task-sheet Date fields such as Start and Finish retain their existing primary text and append a secondary date. Hover over a date cell for the full date.
- **表示専用です。** 日付の入力、曜日、選択、稼働時間、計算、保存は従来どおりです。表示設定は MPO には保存しません。
- **System** uses the JVM FORMAT locale's explicit Unicode `ca` selection, otherwise a supported current-user Windows regional `iCalendarType`. Ordinary Japanese/English locales on a Gregorian system do not automatically enable alternate dates. The explicit FORMAT locale extension code for Chinese lunisolar is <code>ca-chinese</code>; no undocumented Windows registry value is guessed. An explicitly unsupported calendar or out-of-range date never substitutes a different calendar. ISO/Gregorian remains available.

## Current implementation and evidence

`CalendarViewDialogBox` keeps Gregorian day numbers and adds the selected
chronology's month label and a second-line day number under each Gregorian
date. To leave room for that line, alternative-calendar cells show at most two
task cards before the existing `+N more` indicator; ISO-only cells retain three
visible cards. The Windows
current-user setting is read once from `HKCU\Control Panel\International`;
IDs are mapped only where Java's built-in chronology represents the same
calendar. Other Windows IDs and unsupported locale extensions fall back to
Gregorian display. Date arithmetic and task model values are not converted.

### Verification

Run the date/zone and preference tests in independent FORMAT locales (ja/JST and en/America/Los_Angeles) and check the physical Settings dialog:

```text
gradlew.bat :microproject_ui:test --tests "*AlternativeCalendarDisplayTest" --tests "*TimeScaleComponentThemeTest" --tests "*CalendarViewRenderingTest"
gradlew.bat :microproject_ui:guiTest --tests "*PreferencesDialogGuiAcceptanceTest.secondaryCalendarCanBeSelectedWithoutChangingTheOpenedMpo" --tests "*ChangeWorkingTimeDialogGuiAcceptanceTest.robotEnglishAlternativeCalendarExplainsGregorianEditDatesAndTooltips"
```

The preference test physically cancels, then applies Japanese era or Chinese lunisolar mode, reopens Preferences, saves the open current-format MPO to a separate file and reloads that copy. Task identities and dates, the dirty flag, and the original file bytes must not change. The renderer tests cover the Heisei/Reiwa boundary, 1 Ramadan 1445 at the project day boundary immediately after US spring DST, locale-vs-preference priority, and dates outside the Japanese/Umm al-Qura range. Packaged Windows verification is separate from a source or virtual-desktop test.

### Packaged Windows build (2026-12-27)

Checked in the application image from `packageWindowsAppImage`, built from this change, on Windows 11 with Japanese regional settings (`iCalendarType` 1) and a copy of `samples/CCPM sample English.mpo`:

| Setting | Result |
|---|---|
| System regional settings (default) | Gregorian dates only, in the task sheet and the Gantt timescale. |
| Chinese lunisolar | Start and Finish show the Gregorian date with `農暦…` below it, for example `2027/02/15` over `農暦2027/1/10`. Month headers show `2030年7月 (農暦2030/6/1)`. The setting survives a restart. |
| Gregorian only | Returns to single-line Gregorian dates without a restart. |
| Japanese (era years) | `2026/10/26` over `令和8年10月26日`. |

The same open project was saved once under Chinese lunisolar and once under Gregorian only. The two `content.xml` files have 1,151 lines each and differ only in `CurrentDate`, the save time. Reopening the first copy under Japanese era years and saving it again also changed only `CurrentDate`. The calendar choice is not written to `content.xml`, and the source file's bytes did not change.

## Chinese lunisolar calendar / 中国農暦

This offline display uses the same civil-date year/month table as Microsoft .NET 10's [ChineseLunisolarCalendar](https://github.com/dotnet/runtime/blob/v10.0.0/src/libraries/System.Private.CoreLib/src/System/Globalization/ChineseLunisolarCalendar.cs). Its defined range is **1901-02-19 through 2101-01-28**, inclusive. A date outside that range keeps its primary label. The year is the Gregorian year of Chinese New Year. This is **not** Japanese kyūreki, a universal East Asian calendar, or a new working-time calendar.

Date cells and month headers name this calendar: `Lunar 2025/6/1`, or `Lunar 2025/leap 6/1` in a leap month (Japanese: `農暦2025/6/1`, `農暦2025/閏6/1`). Without the name, the second line would read as another Gregorian date. The full tooltip uses the long form after the calendar's name.

中国農暦では 2025年6月25日が通常の6月1日、7月25日が**閏6月1日**です。開始日・終了日欄の併記や稼働時間カレンダーの日付ツールチップで「閏」を確認できます。表示対象の範囲外では推定値を表示しません。

The reviewed .NET reference file has SHA-256 <code>f6a6a3e586571e6afeaa347ad26d7b9ade0a2a160667b62539feac4c6cf7ada6</code>. The small checked-in Java table can be reproduced offline using <code>python scripts/generate_chinese_calendar_table.py ChineseLunisolarCalendar.cs --check</code>. Its MIT license is bundled in the UI JAR at <code>META-INF/licenses/dotnet-calendar.txt</code>. No .NET or ICU runtime is required. Independent fixture source: [Hong Kong Observatory Gregorian–Lunar conversion tables](https://www.hko.gov.hk/en/gts/time/conversion.htm), including [2025 daily CSV](https://data.weather.gov.hk/weatherAPI/hko_data/calendar/nongli_calendar_2025.csv). Future lunar dates follow the pinned published table, not a live astronomical prediction.

**A known future difference.** The pinned .NET table labels **2057-09-28** as lunar **8/30**; the [Hong Kong Observatory 2057 table](https://www.hko.gov.hk/en/gts/time/calendar/text/files/T2057e.txt) starts lunar **9/1** on that date. The labels differ through 2057-10-27 and realign on 2057-10-28. The Observatory [explicitly notes uncertainty around this new moon near midnight](https://www.hko.gov.hk/en/gts/time/conversion.htm). The application follows its documented .NET convention, not a guarantee of agreement with every published calendar. Only the secondary label differs; the Gregorian project date and schedule stay unchanged.

**将来の日付の例：** 2057年9月28日は、本ソフトが採用した.NET表では農暦8月30日、香港天文台の表では9月1日です。新月が真夜中に近く、表によって1日の差が生じます。違うのは併記する暦の日付だけで、プロジェクトの日付は変わりません。

## Calendars outside this implementation

The standard Java 25 runtime includes Japanese, Minguo, Thai Buddhist and Hijrah–Umm al-Qura chronologies; the last is a specific, data-backed Islamic calendar, not all Hijri variants. Windows IDs 3, 4, 7 and 23 correspond to these. Windows `CAL_HIJRI` (6) is **not** interchangeable with Umm al-Qura (23). The standard JDK does not provide lunisolar chronologies. Only the **Chinese** lunisolar calendar defined above is provided separately; Hebrew, Korean Dangi and historical Japanese kyūreki are not implemented. No Gregorian, Minguo, tabular Hijri or guessed leap-month dates are used in their place. Past/future dates outside a supported chronology’s range retain their primary date instead of failing to render.

References: [Java 25 chronology API](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/time/chrono/package-summary.html), [Windows calendar identifiers](https://learn.microsoft.com/en-us/windows/win32/intl/calendar-identifiers). Output formats outside the existing shared Gantt header painter are not asserted to support this preference.
