/*
 * Yaris Monitor - the words the graph and the moments write
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.Locale;

/**
 * Every sentence the graph and the moment screens write, in one place. The
 * screen fills them from the resources, so they follow the language of the
 * phone, and the names of the variables come from the resources too: nothing
 * here is fixed in one language.
 */
public final class GraphLabels
{
	/** the title of the graph screen */
	public String graph = "الرسم البياني";
	/** the button which marks the moment */
	public String markMoment = "علّم اللحظة";
	/** the button which shows every value at the touched moment */
	public String allValues = "كل القيم";
	/** the button which zooms out to the whole trip */
	public String wholeTrip = "كل الرحلة";
	/** said when a trip is older than the raw readings */
	public String perMinute = "بيانات مختصرة لكل دقيقة";
	/** said about a lamp which was already on at the first reading */
	public String lampAtStart = "اللمبة كانت منورة من بداية الرحلة";
	/** the screen says when a mark was seen, not when the fault happened */
	public String seenLater =
		"العلامة دي وقت ما البرنامج شاف التغيير. العطل نفسه ممكن يكون قبلها بثواني.";
	/** the note a driver can add to a mark */
	public String note = "ملاحظة";
	/** the trip is a demo */
	public String demo = "DEMO";
	/** a value which is too old to be shown */
	public String nothing = "--";
	/** the values list: the age of a value */
	public String age = "قبلها بـ %s ث";
	/** the values list: the variable */
	public String variable = "المتغير";
	/** the values list: the value */
	public String value = "القيمة";
	/** the marks list */
	public String marks = "اللحظات";
	/** no marks yet */
	public String noMarks = "مفيش لحظات مسجلة";
	/** the CSV file the graph saves */
	public String csvName = "trip";
	/** the time a moment was seen */
	public String at = "الساعة %s";
	/** a moment where the lamp turned on */
	public String lampOn = "اللمبة نورت";
	/** a moment where the number of codes went up */
	public String codesUp = "عدد الأكواد زاد";
	/** how many codes a moment carries */
	public String codesFormat = " (%d codes)";
	/** the button which picks the variables */
	public String variables = "المتغيرات";
	/** the button which saves the visible range as CSV */
	public String saveCsv = "حفظ CSV";
	/** the text of the graph screen title */
	public String title = "الرسم البياني";
	/** no readings in this trip */
	public String noData = "الرحلة دي مفيهاش قراءات";
	/** a file was saved */
	public String saved = "اتحفظ";
	/** a file could not be saved */
	public String saveFailed = "الملف ما اتحفظش";
	/** the sentence about the moment of a mark */
	public String seen = "العلامة دي وقت ما البرنامج شاف التغيير. العطل نفسه ممكن يكون قبلها بثواني.";
	/** the menu entry which adds a note to a mark */
	public String addNote = "ضيف ملاحظة";
	/** the hint of the note field */
	public String noteHint = "اكتب ملاحظة";
	/** said when a note was saved */
	public String noteSaved = "الملاحظة اتحفظت";

	/**
	 * @param mark a moment
	 * @return the one line which says what happened
	 */
	public String describe(TripMark mark)
	{
		if (mark == null)
		{
			return "";
		}
		if (TripMark.KIND_MANUAL.equals(mark.kind))
		{
			return mark.note.length() > 0 ? mark.note : markMoment;
		}
		if (TripMark.KIND_LAMP_AT_START.equals(mark.kind))
		{
			return lampAtStart;
		}
		if (mark.lampOn && !mark.wasLampOn)
		{
			return lampOn + codes(mark.numCodes);
		}
		return codesUp + codes(mark.numCodes);
	}

	/** the words for a number of codes, in the language of the page */
	public interface Codes
	{
		/**
		 * @param numCodes how many codes the lamp reports
		 * @return the words, with the number already in them
		 */
		String forCount(int numCodes);
	}

	/** set by the page, so one code and twelve codes each read correctly */
	public Codes pluralCodes;

	private String codes(int numCodes)
	{
		if (numCodes <= 0)
		{
			return "";
		}
		Codes words = pluralCodes;
		if (words != null)
		{
			return " " + words.forCount(numCodes);
		}
		return String.format(Locale.US, codesFormat, Integer.valueOf(numCodes));
	}
}
