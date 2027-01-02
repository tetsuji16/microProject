/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.text.ChoiceFormat;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.ui.i18n.UsabilityText;

class UsabilityTranslationsTest {
	private static final Pattern ARGUMENT = Pattern.compile("\\{[0-9]+");

	static PropertyResourceBundle read(String suffix) throws IOException {
		String name = "usability" + suffix + ".properties";
		try (InputStream stream = UsabilityTranslationsTest.class.getResourceAsStream(name)) {
			assertNotNull(stream, name);
			return new PropertyResourceBundle(stream);
		}
	}

	private static List<String> arguments(String pattern) {
		return ARGUMENT.matcher(pattern).results().map(match -> match.group()).distinct().sorted().toList();
	}

	@Test
	void germanValuesAreTranslated() throws IOException {
		var base = read("");
		var german = read("_de");
		for (String key : List.of("preferences.title", "preferences.general", "preferences.display",
				"preferences.save", "preferences.apply", "preferences.cancel", "dialog.yes", "dialog.no"))
			assertNotEquals(base.getString(key), german.getString(key), key);
	}

	@ParameterizedTest
	@ValueSource(strings = { "ar", "cs", "da", "de", "el", "es", "fa", "fi", "fr", "gl", "hi", "it", "ja",
		"kh", "km", "ko", "nl", "pt", "ru", "sk", "sv", "ta", "th", "tr", "uk", "ur", "vi", "zh", "zh_TW" })
	void everyMessageHasTextAndPreservesArguments(String language) throws IOException {
		var base = read("");
		var bundle = read("_" + language);
		assertEquals(base.keySet(), bundle.keySet());
		Locale locale = Locale.forLanguageTag(language.replace('_', '-'));
		for (String key : base.keySet()) {
			String value = bundle.getString(key);
			assertFalse(value.isBlank(), key);
			assertEquals(javax.swing.plaf.basic.BasicHTML.isHTMLString(base.getString(key)),
				javax.swing.plaf.basic.BasicHTML.isHTMLString(value), key);
			assertEquals(base.getString(key).lines().count(), value.lines().count(), key);
			var expected = arguments(base.getString(key));
			assertEquals(expected, arguments(value), key);
			if (!expected.isEmpty()) {
				var format = new MessageFormat(value, locale);
				assertFormats(key, new MessageFormat(base.getString(key), locale), format);
				assertEquals(expected.size(), format.getFormatsByArgumentIndex().length, key);
				for (int count : new int[] { 0, 1, 2 })
					assertEquals(List.of(), arguments(format.format(new Object[] { count, 10, 20, 30, 40, 50 })), key);
			}
		}
	}

	@ParameterizedTest
	@CsvSource({
		"ar, التفضيلات, نعم, لا, إلغاء",
		"cs, Předvolby, Ano, Ne, Zrušit",
		"da, Indstillinger, Ja, Nej, Annuller",
		"de, Einstellungen, Ja, Nein, Abbrechen",
		"el, Προτιμήσεις, Ναι, Όχι, Ακύρωση",
		"es, Preferencias, Sí, No, Cancelar",
		"fa, تنظیمات, بله, خیر, لغو",
		"fi, Asetukset, Kyllä, Ei, Peruuta",
		"fr, Préférences, Oui, Non, Annuler",
		"gl, Preferencias, Si, Non, Cancelar",
		"hi, प्राथमिकताएँ, हाँ, नहीं, रद्द करें",
		"it, Preferenze, Sì, No, Annulla",
		"ja, 環境設定, はい(Y), いいえ(N), キャンセル(C)",
		"kh, ចំណូលចិត្ត, បាទ/ចាស, ទេ, បោះបង់",
		"km, ចំណូលចិត្ត, បាទ/ចាស, ទេ, បោះបង់",
		"ko, 기본 설정, 예, 아니요, 취소",
		"nl, Voorkeuren, Ja, Nee, Annuleren",
		"pt, Preferências, Sim, Não, Cancelar",
		"ru, Параметры, Да, Нет, Отмена",
		"sk, Predvoľby, Áno, Nie, Zrušiť",
		"sv, Inställningar, Ja, Nej, Avbryt",
		"ta, விருப்பத்தேர்வுகள், ஆம், இல்லை, ரத்து",
		"th, การกำหนดลักษณะ, ใช่, ไม่, ยกเลิก",
		"tr, Tercihler, Evet, Hayır, İptal",
		"uk, Параметри, Так, Ні, Скасувати",
		"ur, ترجیحات, ہاں, نہیں, منسوخ کریں",
		"vi, Tùy chọn, Có, Không, Hủy",
		"zh, 首选项, 是, 否, 取消",
		"zh-CN, 首选项, 是, 否, 取消",
		"zh-TW, 偏好設定, 是, 否, 取消"
	})
	void localizedPromptsUseTheSelectedLanguage(String tag, String title, String yes, String no, String cancel)
			throws IOException {
		Locale locale = Locale.forLanguageTag(tag);
		assertEquals(title, UsabilityText.text("preferences.title", null, locale));
		assertEquals(yes, UsabilityText.text("dialog.yes", null, locale));
		assertEquals(no, UsabilityText.text("dialog.no", null, locale));
		assertEquals(cancel, UsabilityText.text("dialog.cancel", null, locale));

		var base = read("");
		var bundle = read("_" + (tag.equals("zh-CN") ? "zh" : tag.replace('-', '_')));
		for (String key : List.of("ccpm.retractPrompt", "ccpm.planReadOnly",
				"ccpm.navigation.history", "ccpm.navigation.stale", "leveling.clear.confirm",
				"recovery.prompt", "recovery.discard.confirm", "ribbonTransfer.confirmOverwrite")) {
			String text = UsabilityText.text(key, null, locale);
			assertEquals(bundle.getString(key), text, key);
			assertNotEquals(base.getString(key), text, key);
		}
	}

	@Test
	void taiwanesePromptsDistinguishRecoveryDataFromTheOriginal() {
		assertEquals("資源平衡", UsabilityText.text("leveling.title", null, Locale.TAIWAN));
		assertEquals("要捨棄此文件的復原資料嗎？\n{0}\n原始位置：{1}\n儲存時間：{2}\n\n"
			+ "原始檔案不會被刪除。捨棄的復原資料無法還原。",
			UsabilityText.text("recovery.discard.confirm", null, Locale.TAIWAN));
	}

	private static void assertFormats(String key, MessageFormat base, MessageFormat translation) {
		var expected = base.getFormatsByArgumentIndex();
		var actual = translation.getFormatsByArgumentIndex();
		assertEquals(expected.length, actual.length, key);
		for (int i = 0; i < expected.length; i++) {
			// Japanese uses the same counter for every quantity in these two messages.
			if (i == 0 && translation.getLocale().equals(Locale.JAPANESE)
					&& (key.equals("gantt.duration.changed") || key.equals("customReport.summary"))) {
				assertEquals(java.text.NumberFormat.getIntegerInstance(Locale.JAPANESE), actual[i], key);
				continue;
			}
			assertEquals(expected[i] == null ? null : expected[i].getClass(),
				actual[i] == null ? null : actual[i].getClass(), key + " argument " + i);
			if (expected[i] instanceof ChoiceFormat choice) {
				var translated = (ChoiceFormat) actual[i];
				assertArrayEquals(choice.getLimits(), translated.getLimits(), key);
				for (int branch = 0; branch < choice.getFormats().length; branch++) {
					String original = choice.getFormats()[branch].toString();
					String text = translated.getFormats()[branch].toString();
					assertFalse(text.isBlank(), key);
					assertEquals(arguments(original), arguments(text), key);
					assertEquals(numberArguments(original), numberArguments(text), key);
				}
			}
		}
	}

	private static List<String> numberArguments(String pattern) {
		return Pattern.compile("\\{[0-9]+,number(?:,[^}]+)?}").matcher(pattern).results()
			.map(match -> match.group()).sorted().toList();
	}
}
