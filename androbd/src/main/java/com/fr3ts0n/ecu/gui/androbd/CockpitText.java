/*
 * Yaris Monitor - the numbers a cockpit shows
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.Locale;

/**
 * The cockpit wording: Western digits in every language, and "--" for a value
 * that is not there.
 */
public final class CockpitText
{
	/** shown instead of a number which is missing or too old */
	public static final String MISSING = "--";

	private CockpitText()
	{
		// static use only
	}

	/**
	 * @param value the reading, NaN when missing
	 * @param decimals how many decimals to show
	 * @return the number with Western digits, or "--"
	 */
	public static String number(double value, int decimals)
	{
		if (Double.isNaN(value) || Double.isInfinite(value))
		{
			return MISSING;
		}
		switch (decimals)
		{
			case 0:
				return String.format(Locale.US, "%.0f", Double.valueOf(value));
			case 1:
				return String.format(Locale.US, "%.1f", Double.valueOf(value));
			case 2:
				return String.format(Locale.US, "%.2f", Double.valueOf(value));
			default:
				return String.format(Locale.US, "%." + decimals + "f", Double.valueOf(value));
		}
	}

	/**
	 * @param value the reading
	 * @param maxDecimals how many decimals at most
	 * @return the number without trailing zeros, or "--"
	 */
	public static String numberTrimmed(double value, int maxDecimals)
	{
		if (Double.isNaN(value) || Double.isInfinite(value))
		{
			return MISSING;
		}
		String text = number(value, maxDecimals);
		if (text.indexOf('.') < 0)
		{
			return text;
		}
		int end = text.length();
		while (end > 0 && text.charAt(end - 1) == '0')
		{
			end--;
		}
		if (end > 0 && text.charAt(end - 1) == '.')
		{
			end--;
		}
		return text.substring(0, end);
	}
}
