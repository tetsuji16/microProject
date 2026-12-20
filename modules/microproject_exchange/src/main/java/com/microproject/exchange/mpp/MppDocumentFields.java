/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.util.UUID;

import org.mpxj.ProjectProperties;

import com.microproject.model.task.Project;

/** Keep only fields outside the editable model. Never retain the imported MPXJ document. */
public record MppDocumentFields(String title, String author, String subject, String company, String keywords,
		String category, String template, String presentationFormat, String language, String contentType,
		String contentStatus, String documentVersion, String currencyCode, String currencySymbol,
		Integer currencyDigits, Integer fiscalMonth, java.time.LocalDateTime start, long importedStart,
		UUID guid, boolean splitInProgressTasks, boolean honorConstraints) {
	public static void capture(Project model, ProjectProperties source) {
		model.getOrCreateTransientDocumentState(MppDocumentFields.class, () -> new MppDocumentFields(
			source.getProjectTitle(), source.getAuthor(), source.getSubject(), source.getCompany(), source.getKeywords(),
			source.getCategory(), source.getTemplate(), source.getPresentationFormat(), source.getLanguage(),
			source.getContentType(), source.getContentStatus(), source.getDocumentVersion(),
			source.getCurrencyCode(), source.getCurrencySymbol(), source.getCurrencyDigits(),
			source.getFiscalYearStartMonth(), source.getStartDate(), model.getStartDate(),
			source.getGUID(), source.getSplitInProgressTasks(), source.getHonorConstraints()));
	}

	void apply(Project model, ProjectProperties target) {
		if (model.isForward() && start != null && model.getStartDate() == importedStart) target.setStartDate(start);
		target.setFiscalYearStartMonth(fiscalMonth);
		if (target.getProjectTitle() == null || target.getProjectTitle().isEmpty()) target.setProjectTitle(title);
		target.setAuthor(author);
		target.setSubject(subject);
		target.setCompany(company);
		target.setKeywords(keywords);
		target.setCategory(category);
		target.setTemplate(template);
		target.setPresentationFormat(presentationFormat);
		target.setLanguage(language);
		target.setContentType(contentType);
		target.setContentStatus(contentStatus);
		target.setDocumentVersion(documentVersion);
		target.setCurrencyCode(currencyCode);
		target.setCurrencySymbol(currencySymbol);
		target.setCurrencyDigits(currencyDigits);
		target.setGUID(guid);
		target.setSplitInProgressTasks(splitInProgressTasks);
		target.setHonorConstraints(honorConstraints);
	}
}
