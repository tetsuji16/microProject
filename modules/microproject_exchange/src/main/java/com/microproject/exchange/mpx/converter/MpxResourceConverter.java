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
package com.microproject.exchange.mpx.converter;

import java.util.Date;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.Rate;
import com.microproject.i18n.Messages;
import com.microproject.interval.ValueObjectForInterval;
import com.microproject.interval.InvalidValueObjectForIntervalException;
import com.microproject.model.costing.CostRate;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.Resource;

import org.mpxj.ProjectCalendar;

/**
 * Converts an MPXJ Resource into a microproject Resource.
 * Resource values represented by the local model are mapped, including
 * time-phased availability periods.
 * @author Laurent Chretienneau
 */
public class MpxResourceConverter {
	private MpxCalendarConverter calendarConverter = new MpxCalendarConverter();

	public void from(org.mpxj.Resource mpxResource, Resource resource, MpxImportState state) {
		DurationDefaults defaults = MpxProjectConverter.durationDefaults(state.getMpxProjectFile() == null ? null
			: state.getMpxProjectFile().getProjectProperties());
		// Parse and validate interval and scalar availability before changing any target fields.
		MpxResourceAvailabilityConverter.from(mpxResource, resource.getAvailabilityTable());
		boolean material = state.isNativeMpoSnapshot() && mpxResource.getType() == org.mpxj.ResourceType.MATERIAL;
		// A material of another program's file. Its price is brought to this model's amount per unit below.
		boolean externalMaterial = !state.isNativeMpoSnapshot() && mpxResource.getType() == org.mpxj.ResourceType.MATERIAL;
		if (material || externalMaterial) {
			resource.setResourceTypeKind(com.microproject.model.resource.ResourceType.Kind.MATERIAL);
			if (mpxResource.getMaterialLabel() != null)
				resource.setMaterialLabel(mpxResource.getMaterialLabel());
		}
		if (mpxResource.getType() == org.mpxj.ResourceType.COST)
			resource.setResourceTypeKind(com.microproject.model.resource.ResourceType.Kind.COST);
		// An earlier version keeps the saved kind when it makes the resource a material or a cost.
		var savedKind = state.getNativeResourceKind(mpxResource.getUniqueID());
		if (savedKind != null && mpxResource.getType() == org.mpxj.ResourceType.WORK)
			resource.setResourceTypeKind(savedKind);
		if (mpxResource.getName() != null)
			resource.setName(mpxResource.getName());
		if (mpxResource.getNotes() != null)
			resource.setNotes(mpxResource.getNotes());
		resource.setGeneric(mpxResource.getGeneric());
		if (mpxResource.getGroup() != null)
			resource.setGroup(mpxResource.getGroup());
		if (mpxResource.getInitials() != null)
			resource.setInitials(mpxResource.getInitials());
		if (mpxResource.getEmailAddress() != null)
			resource.setEmailAddress(mpxResource.getEmailAddress());
		if (mpxResource.getID() != null)
			resource.setId(mpxResource.getID().longValue());
		if (mpxResource.getUniqueID() != null)
			resource.setUniqueId(mpxResource.getUniqueID().longValue());
		if (mpxResource.getAccrueAt() != null)
			resource.setAccrueAt(mpxResource.getAccrueAt().getValue());
		Integer mpxResourceUid = mpxResource.getUniqueID();
		Long resourceUid = mpxResourceUid == null ? null : Long.valueOf(mpxResourceUid.longValue());
		var materialRates = state.getRawMpoMaterialRates(resourceUid);
		if (material) {
			importMpoMaterialRateRows(resource, materialRates);
		} else for (int tableIndex = 0; tableIndex < org.mpxj.CostRateTable.MAX_TABLES; tableIndex++) {
			// MPXJ and the domain both number tables A-E as 0-4.
			org.mpxj.CostRateTable sourceTable = mpxResource.getCostRateTable(tableIndex);
			if (sourceTable == null || sourceTable.isEmpty()) continue;
			com.microproject.model.costing.CostRateTable targetTable = resource.getCostRateTable(tableIndex);
			for (org.mpxj.CostRateTableEntry sourceEntry : sourceTable) {
				Date startDate = MpxDates.toDate(sourceEntry.getStartDate());
				CostRate targetEntry;
				if (startDate == null || org.mpxj.common.LocalDateTimeHelper.START_DATE_NA.equals(sourceEntry.getStartDate())) {
					targetEntry = (CostRate) targetTable.getList().getFirst();
				} else {
					long start = startDate.getTime();
					ValueObjectForInterval existing = targetTable.findActive(start);
					if (existing != null && existing.getStart() == start) targetEntry = (CostRate) existing;
					else {
						try { targetEntry = (CostRate) targetTable.newValueObject(start); }
						catch (com.microproject.interval.InvalidValueObjectForIntervalException invalid) {
							throw new IllegalArgumentException("Invalid resource cost-rate effective date", invalid);
						}
					}
				}
				// MPXJ rounds yearly amounts down on read, so prefer the source XML here as well.
				MpxImportState.RawMspdiRateRow rawRow = state.getRawMspdiRateRow(resourceUid, tableIndex,
					startDate == null || org.mpxj.common.LocalDateTimeHelper.START_DATE_NA.equals(sourceEntry.getStartDate())
						? null : MpxDates.toModelWallTime(sourceEntry.getStartDate()));
				Rate standard = rawRow != null && rawRow.standardRate() != null ? rawRow.standardRate()
					: fromMpxRate(sourceEntry.getStandardRate(), defaults);
				Rate overtime = rawRow != null && rawRow.overtimeRate() != null ? rawRow.overtimeRate()
					: fromMpxRate(sourceEntry.getOvertimeRate(), defaults);
				if (externalMaterial) {
					standard = materialPrice(standard, rawRow != null && rawRow.standardRate() != null, defaults);
					overtime = noMaterialOvertime(overtime, resource, state);
				}
				targetEntry.setStandardRate(importedRate(resource, standard, defaults));
				targetEntry.setOvertimeRate(importedRate(resource, overtime, defaults));
				if (sourceEntry.getCostPerUse() != null)
					targetEntry.setCostPerUse(sourceEntry.getCostPerUse().doubleValue());
				Date endDate = MpxDates.toDate(sourceEntry.getEndDate());
				if (endDate != null && !org.mpxj.common.LocalDateTimeHelper.END_DATE_NA.equals(sourceEntry.getEndDate())
						&& !targetEntry.isFirst()) targetEntry.setEnd(endDate.getTime());
			}
		}
		// MSPDI represents table A's current value as Resource scalar fields. MPXJ's
		// reader ignores those scalar defaults when a Rates collection is present,
		// so prefer the values captured by MspImporter from the source XML.
		MpxImportState.RawMspdiResourceRates rawRates = state.getRawMspdiResourceRates(resourceUid);
		// Dated table A rows are native material data; the scalar is only a fallback when A has no rows.
		boolean explicitMaterialTableA = material && materialRates.stream().anyMatch(row -> row.table() == 0);
		if (rawRates != null && !explicitMaterialTableA) {
			if (rawRates.standardRate() != null)
				resource.setStandardRate(material ? validateNativeMaterialScalar(rawRates.standardRate(), false)
					: externalMaterial ? materialPrice(rawRates.standardRate(), true, defaults)
					: importedRate(resource, rawRates.standardRate(), defaults));
			if (rawRates.overtimeRate() != null)
				resource.setOvertimeRate(material ? validateNativeMaterialScalar(rawRates.overtimeRate(), true)
					: externalMaterial ? noMaterialOvertime(rawRates.overtimeRate(), resource, state)
					: importedRate(resource, rawRates.overtimeRate(), defaults));
			if (rawRates.costPerUse() != null) resource.setCostPerUse(rawRates.costPerUse().doubleValue());
		} else if (!material) {
			if (mpxResource.getStandardRate() != null) {
				Rate standard = fromMpxRate(mpxResource.getStandardRate(), defaults);
				resource.setStandardRate(externalMaterial ? materialPrice(standard, false, defaults)
					: importedRate(resource, standard, defaults));
			}
			if (mpxResource.getOvertimeRate() != null) {
				Rate overtime = fromMpxRate(mpxResource.getOvertimeRate(), defaults);
				resource.setOvertimeRate(externalMaterial ? noMaterialOvertime(overtime, resource, state)
					: importedRate(resource, overtime, defaults));
			}
			if (mpxResource.getCostPerUse() != null)
				resource.setCostPerUse(mpxResource.getCostPerUse().doubleValue());
		}

		// convert calendar
		WorkCalendar calendar;
		ProjectCalendar mpxCalendar = mpxResource.getCalendar();
		if (state.isAggregateSnapshot() && mpxCalendar != null && mpxCalendar.isDerived()
				&& mpxCalendar.getParent() != null && mpxCalendar.getCalendarExceptions().isEmpty()
				&& mpxCalendar.getWorkWeeks().isEmpty()) {
			boolean hasOverrides = false;
			for (var day : java.time.DayOfWeek.values())
				if (mpxCalendar.getCalendarHours(day) != null || mpxCalendar.getCalendarDayType(day) != org.mpxj.DayType.DEFAULT) hasOverrides = true;
			if (!hasOverrides) mpxCalendar = mpxCalendar.getParent();
		}
		if (mpxCalendar == null) {
			calendar = state.getProjectBaseCalendar();
		} else {
			calendar = state.getImportedCalendar(mpxCalendar);
			if (calendar == null) {
				calendar = WorkingCalendar.getStandardBasedInstance();
				calendar.setName(mpxResource.getName());
				calendarConverter.from(mpxCalendar, (WorkingCalendar) calendar, state);
				state.registerImportedCalendar(calendar, mpxCalendar);
			}
		}
		resource.setWorkCalendar(calendar);
		MpxCustomFieldsConverter.from(mpxResource, resource,
			com.microproject.exchange.serialize.CustomFieldsMapper.getInstance().resourceMaps, defaults);
	}

	private static void importMpoMaterialRateRows(Resource resource, java.util.List<MpxImportState.RawMpoMaterialRate> rows) {
		var explicitEnds = new java.util.IdentityHashMap<CostRate, Long>();
		for (MpxImportState.RawMpoMaterialRate row : rows) {
			var table = resource.getCostRateTable(row.table());
			CostRate entry;
			if (row.effectiveStart() == null) entry = (CostRate) table.getList().getFirst();
			else {
				try { entry = (CostRate) table.newValueObject(row.effectiveStart()); }
				catch (InvalidValueObjectForIntervalException invalid) {
					throw new IllegalArgumentException("Invalid native material rate effective date", invalid);
				}
			}
			entry.setStandardRate(new Rate(row.standardRate(), com.microproject.datatype.TimeUnit.NON_TEMPORAL));
			entry.setOvertimeRate(new Rate(0D, com.microproject.datatype.TimeUnit.NON_TEMPORAL));
			entry.setCostPerUse(row.costPerUse());
			if (row.effectiveEnd() != null) explicitEnds.put(entry, row.effectiveEnd());
		}
		// New entries split the preceding interval; preserve the explicit end after all starts exist.
		explicitEnds.forEach(CostRate::setEnd);
	}

	private static Rate importedRate(Resource resource, Rate rate, DurationDefaults defaults) {
		return !resource.isLabor() && !resource.isMaterial()
			? rate.toUnitless(defaults) : rate;
	}

	/**
	 * The price of one unit of a material. A file can give it as a rate per time, which a material cannot have;
	 * the amount stays. The XML of Microsoft Project stores that amount per hour, MPXJ per the unit it names.
	 */
	private static Rate materialPrice(Rate rate, boolean fromXml, DurationDefaults defaults) {
		if (rate.isNonTemporal()) return rate;
		return fromXml ? new Rate(rate.getValue() * Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS, defaults),
			com.microproject.datatype.TimeUnit.NON_TEMPORAL) : rate.toUnitless(defaults);
	}

	/** A material has no overtime rate; a file that gives one is named to the user. */
	private static Rate noMaterialOvertime(Rate rate, Resource resource, MpxImportState state) {
		if (Math.abs(rate.getValue()) > 0D)
			state.addLostAmount(resource.getName() + ": " + Messages.getString("Text.materialOvertimeRate"));
		return new Rate(0D, com.microproject.datatype.TimeUnit.NON_TEMPORAL);
	}

	private static Rate fromMpxRate(org.mpxj.Rate rate, DurationDefaults defaults) {
		if (rate == null) return new Rate();
		int unit = MpxUtils.toProjectTimeUnit(rate.getUnits());
		return new Rate(rate.getAmount() / Duration.timeUnitFactor(unit, defaults), unit);
	}

	private static Rate validateNativeMaterialScalar(Rate rate, boolean overtime) {
		if (!Double.isFinite(rate.getValue()) || rate.getValue() != 0D && (overtime || !rate.isNonTemporal()))
			throw new IllegalArgumentException("Unsupported MPO material scalar rate");
		return new Rate(rate.getValue(), com.microproject.datatype.TimeUnit.NON_TEMPORAL);
	}
}
