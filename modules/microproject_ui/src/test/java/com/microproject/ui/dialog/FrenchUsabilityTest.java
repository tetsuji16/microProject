/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.text.MessageFormat;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.LOCALE)
class FrenchUsabilityTest {
	@Test
	void criticalChainAndLevelingUseDistinctFrenchTerms() {
		try (var locale = LocaleOracleFixture.use("fr-FR")) {
			assertEquals("Préférences", UsabilityStrings.text("preferences.title"));
			assertEquals("Projets récents et épinglés", UsabilityStrings.text("welcome.recent"));
			assertEquals("Début actuel", new ResourceLevelingDialogBox.ChangeTableModel(null).getColumnName(1));
			assertEquals("Appliquer le nivellement", UsabilityStrings.text("leveling.apply"));
			assertEquals("Utiliser la gestion de projet par chaîne critique (CCPM)", UsabilityStrings.text("ccpm.enabled"));
			assertEquals("Effacer le plan de la chaîne critique et tous les retards dus au nivellement ? "
				+ "Vous pouvez annuler cette opération.", UsabilityStrings.text("ccpm.clearPrompt"));
			assertEquals("Effacer le nivellement pour A (2 tâche(s)) ? Les fractionnements manuels des tâches seront conservés.",
				MessageFormat.format(UsabilityStrings.text("leveling.clear.confirm"), "A", 2));
		}
	}

	@Test
	void ccpmMessagesReferToTheCriticalChain() throws IOException {
		var base = UsabilityTranslationsTest.read("");
		var french = UsabilityTranslationsTest.read("_fr");
		for (String key : base.keySet()) {
			if (base.getString(key).toLowerCase(Locale.ROOT).contains("critical chain"))
				assertTrue(
					french.getString(key).toLowerCase(Locale.ROOT).contains("chaîne critique"), key);
		}
	}
}
