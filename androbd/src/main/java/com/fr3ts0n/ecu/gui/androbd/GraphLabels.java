/*
 * Yaris Monitor - the words the graph and the moments write
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.Locale;

/**
 * Every word the graph writes, in one place: the Arabic name of each variable,
 * and the few sentences the moment screens need. The names are the ones the
 * cockpit pages use, so a reading is called the same thing everywhere.
 */
public final class GraphLabels implements TripSeries.PidNames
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
	public String codesFormat = " (%d كود)";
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

	/**
	 * @param pid the PID code
	 * @param ofs the offset inside the answer
	 * @return the Arabic name of the variable
	 */
	@Override
	public String mnemonicOf(int pid, int ofs)
	{
		switch (pid)
		{
			case 0x01:
				return "اللمبة والأكواد";
			case 0x04:
				return "حمل المحرك";
			case 0x05:
				return "حرارة المياه";
			case 0x06:
				return "تصحيح وقود قصير";
			case 0x07:
				return "تصحيح وقود طويل";
			case 0x0C:
				return "دوران المحرك";
			case 0x0D:
				return "السرعة";
			case 0x0E:
				return "توقيت الإشعال";
			case 0x0F:
				return "هواء السحب";
			case 0x10:
				return "تدفق الهواء";
			case 0x11:
				return "الخانق";
			case 0x14:
				return "أكسجين 1";
			case 0x15:
				return "أكسجين 2";
			case 0x42:
				return "البطارية";
			case 0x45:
				return "الخانق النسبي";
			case 0x47:
				return "حساس الخانق 2";
			case 0x49:
				return "الدواسة";
			case 0x4A:
				return "الدواسة 2";
			case 0x4C:
				return "الخانق المأمور";
			case ThrottleSensorDifference.SYNTHETIC_PID:
				return ThrottleSensorDifference.LABEL;
			default:
				return String.format(Locale.US, "PID %02X", Integer.valueOf(pid));
		}
	}

	/**
	 * @param pid the PID code
	 * @param ofs the offset inside the answer
	 * @return the units of the variable
	 */
	@Override
	public String unitsOf(int pid, int ofs)
	{
		switch (pid)
		{
			case 0x01:
			case 0x14:
			case 0x15:
				return "";
			case 0x05:
			case 0x0F:
				return "°C";
			case 0x0C:
				return "RPM";
			case 0x0D:
				return "كم/س";
			case 0x0E:
				return "°";
			case 0x10:
				return "جم/ث";
			case 0x42:
			case ThrottleSensorDifference.SYNTHETIC_PID:
				return "V";
			default:
				return "%";
		}
	}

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

	private String codes(int numCodes)
	{
		if (numCodes <= 0)
		{
			return "";
		}
		return String.format(Locale.US, codesFormat, Integer.valueOf(numCodes));
	}
}
