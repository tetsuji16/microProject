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
package com.microproject.util;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Locale;

import org.apache.commons.lang3.time.DateUtils;

import com.microproject.timescale.ExtendedDateFormat;

/**
 * Utility methods on Date
 */
public class DateTime {
	
	public static GregorianCalendar calendarInstance() {
		GregorianCalendar cal = new GregorianCalendar();
		cal.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
		return cal;
	}
	public static GregorianCalendar calendarInstance(int year, int month, int day) {
		GregorianCalendar cal = calendarInstance();
		setCalendar(year, month, day, cal);
		return cal;	
	}
	public static void setCalendar(int year, int month, int day,Calendar cal) {
		cal.set(Calendar.YEAR,year);
		cal.set(Calendar.MONTH,month);
		cal.set(Calendar.DAY_OF_MONTH,day);
		cal.set(Calendar.HOUR_OF_DAY,0);
		cal.set(Calendar.MINUTE,0);
		cal.set(Calendar.SECOND,0);
		cal.set(Calendar.MILLISECOND,0);
	}

	public static SimpleDateFormat dateFormatInstance() {
		return (SimpleDateFormat) DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, Locale.getDefault());
	}
	public static SimpleDateFormat utcDateFormatInstance() {
		SimpleDateFormat f = (SimpleDateFormat) DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, Locale.getDefault());
		f.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
		return f;
	}
	public static ExtendedDateFormat extendedUtcDateFormatInstance() {
		return extendedUtcDateFormatInstance(Locale.getDefault());
	}
	public static ExtendedDateFormat extendedUtcDateFormatInstance(Locale locale) {
		Locale effectiveLocale = locale == null ? Locale.getDefault() : locale;
		return extendedUtcDateFormatInstance(
				((SimpleDateFormat) DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, effectiveLocale)).toPattern(),
				effectiveLocale);
	}
	/**
	 * Creates a formatter for GMT-read millisecond values.
	 *
	 * @param pattern the pattern, possibly starting with a quarter or half prefix
	 * @param locale the locale of the formatted fields; null uses the default locale
	 * @return a formatter that reads its input in GMT
	 */
	public static ExtendedDateFormat extendedUtcDateFormatInstance(String pattern, Locale locale) {
		return new ExtendedDateFormat(pattern, locale == null ? Locale.getDefault() : locale);
	}
	
	public static DateFormat utcShortDateFormatInstance() {
		DateFormat f = DateFormat.getDateInstance(DateFormat.SHORT);
		f.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
		return f;
	}
	public static SimpleDateFormat dateFormatInstance(String pattern) {
		SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.getDefault());
//		SimpleDateFormat f = new SimpleDateFormat();
		f.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
		return f;
	}
	
	
	/**
	 * Today's date in the clock's zone, as GMT-read midnight milliseconds.
	 * Microsoft Project uses the current date as the default start date:
	 * https://support.microsoft.com/en-us/office/set-the-start-date-or-finish-date-for-your-project-in-project-desktop-486b5f04-e647-40d9-8298-ba42613ae6d4
	 * The date is read from the local clock at the boundary and stored as GMT
	 * 00:00 of that date (docs/architecture/ADR-0003-date-time-api.md).
	 */
	public static long midnightToday() {
		return midnightToday(Clock.systemDefaultZone());
	}
	public static long midnightToday(Clock clock) {
		return LocalDate.now(clock).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
	}
	public static long midnightTomorrow() {
		return midnightTomorrow(Clock.systemDefaultZone());
	}
	public static long midnightTomorrow(Clock clock) {
		return LocalDate.now(clock).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
	}

	public static long midnightNextDay(long d) {
		d = dayFloor(d);
		GregorianCalendar cal = calendarInstance();
		cal.setTimeInMillis(d);
		cal.add(Calendar.DATE,1);
		return cal.getTimeInMillis();
	}
	
	private static final class Holder {
		static final Date ZERO_DATE = new Date(0); // flyweight for 0 date
		static final Calendar MAX_CALENDAR = calendarInstance(2050,Calendar.JANUARY,0); // never handed out directly
		static final Calendar ZERO_CALENDAR = zeroCalendar(); // never handed out directly
		static final Date MAX_DATE = MAX_CALENDAR.getTime(); // flyweight for maximum allowed date
		private static Calendar zeroCalendar() {
			Calendar cal = calendarInstance();
			cal.setTimeInMillis(0);
			return cal;
		}
	}
	public static Date getZeroDate() {
		return Holder.ZERO_DATE;
	}
	public static final Date NA_TIME= new Date(1); // 1 ms after time 0

	/** Returns a copy of the maximum allowed date; callers may modify it freely. */
	public static Calendar getMaxCalendar() {
		return (Calendar) Holder.MAX_CALENDAR.clone();
	}
	/** Returns a copy of the zero date calendar; callers may modify it freely. */
	public static Calendar getZeroCalendar() {
		return (Calendar) Holder.ZERO_CALENDAR.clone();
	}
	public static Date getMaxDate() {
		return Holder.MAX_DATE;
	}
	
	public static Date max(Date date1, Date date2) {
		return date1.after(date2) ? date1 : date2;
	}
	public static Date min(Date date1, Date date2) {
		return date1.before(date2) ? date1 : date2;
	}


	public static long closestDate(double value) {
		return closestDate(Math.round(value));
	}
	public static long closestDate(long date) {
		Calendar cal = DateTime.calendarInstance();
		cal.setTimeInMillis(date);
	//	cal.set(Calendar.SECOND,0); // now going to seconds
		cal.set(Calendar.MILLISECOND,0);
		return cal.getTimeInMillis();
	}
	public static long hourFloor(long date) {
		Calendar cal = DateTime.calendarInstance();
		cal.setTimeInMillis(date);
		cal.set(Calendar.MINUTE,0);
		cal.set(Calendar.SECOND,0);
		cal.set(Calendar.MILLISECOND,0);
		
		return cal.getTimeInMillis();
	}
	public static long dayFloor(long date) {
		Calendar cal = DateTime.calendarInstance();
		cal.setTimeInMillis(date);
		cal.set(Calendar.MINUTE,0);
		cal.set(Calendar.SECOND,0);
		cal.set(Calendar.MILLISECOND,0);
		cal.set(Calendar.HOUR_OF_DAY,0);
		return cal.getTimeInMillis();
	}
	public static Date dayFloor(Date date) {
		return new Date(dayFloor(date.getTime()));
	}
	public static long minuteFloor(long date) {
		Calendar cal = DateTime.calendarInstance();
		cal.setTimeInMillis(date);
		cal.set(Calendar.MILLISECOND,0);
		cal.set(Calendar.SECOND,0);
		
		return cal.getTimeInMillis();
	}

	public static long nextDay(long day) {
		GregorianCalendar d = DateTime.calendarInstance();
		d.setTimeInMillis(day);
		d.add(GregorianCalendar.DAY_OF_MONTH,1);
		return d.getTimeInMillis();
	}

	public static long hour24() {
		GregorianCalendar cal = DateTime.calendarInstance();
		cal.setTimeInMillis(0);
		cal.set(GregorianCalendar.HOUR_OF_DAY,24);
		return cal.getTimeInMillis();
	}
	
	public static long gmt(Date date) {
		if (date==null) 
			return 0;
		long offsetMinutes = calendarInstance().getTimeZone().getOffset(date.getTime()) / 60000L;
		return date.getTime() - (isGmtConvertion()? 60000L * offsetMinutes : 0);
	}
	public static Date fromGmt(Date date) {
		if (date==null) 
			return null;
		long offsetMinutes = calendarInstance().getTimeZone().getOffset(date.getTime()) / 60000L;
		return new Date(date.getTime() + (isGmtConvertion()? 60000L * offsetMinutes : 0));
	}
	public static long fromGmt(long d) {
		if (d==0) 
			return 0;
		Date date = new Date(d);
		long offsetMinutes = calendarInstance().getTimeZone().getOffset(date.getTime()) / 60000L;
		return new Date(date.getTime() + (isGmtConvertion()? 60000L * offsetMinutes: 0)).getTime();
		
	}
	public static Date gmtDate(Date date) {
		return new Date(gmt(date));
	}
	
	/**
	 * Get an integer for the date in form YYYYMMDD where the months go from 1 to 12 (unlike calendar where they go from 0 to 11)
	 * @param date
	 * @return
	 */
	public static int toId(long date) {
		GregorianCalendar cal = DateTime.calendarInstance();
		cal.setTimeInMillis(date);
		return cal.get(Calendar.YEAR) * 10000 + (1+cal.get(Calendar.MONTH)) * 100 + cal.get(Calendar.DAY_OF_MONTH);
	}
	/**
	 * Get an integer for the date in form YYYYMMDD where the months go from 1 to 12 (unlike calendar where they go from 0 to 11)
	 * @param date
	 * @return
	 */
	public static long fromId(int id) {
		GregorianCalendar cal = DateTime.calendarInstance(id/10000,(id/100)%100-1,id%100);
		return cal.getTimeInMillis();
		
	}
	
	/**
	 * Get an integer for the date in form YYYYMMDD where the months go from 1 to 12 (unlike calendar where they go from 0 to 11)
	 * @param date
	 * @return
	 */
	public static int currentToYYMM() {
		GregorianCalendar cal = DateTime.calendarInstance();
		return (cal.get(Calendar.YEAR) % 100) * 100 + (1+cal.get(Calendar.MONTH));
		
	}
	
	
	 private static final long ONE_HOUR = 60 * 60 * 1000L;
	 public static long daysBetween(Date d1, Date d2){
	    return ( (d2.getTime() - d1.getTime() + ONE_HOUR) / 
	                  (ONE_HOUR * 24));
	  }
	 
	private static boolean gmtConvertion=true; //claur added
	public static boolean isGmtConvertion() {
		return gmtConvertion;
	}
	public static void setGmtConvertion(boolean gmt) {
		gmtConvertion = gmt;
	}
	 
}
