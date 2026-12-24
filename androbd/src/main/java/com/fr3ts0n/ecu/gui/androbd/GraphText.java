/*
 * Yaris Monitor - the numbers and the times the graph writes
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.Locale;
import java.util.TimeZone;

/**
 * The words and the numbers on the graph, always with Western digits.
 * <p>
 * Pure Java, so a test can read exactly what the screen will say.
 */
public final class GraphText
{
	private static final long HOUR_MS = 60L * 60L * 1000L;
	private static final long MINUTE_MS = 60L * 1000L;

	private GraphText()
	{
		// static use only
	}

	/**
	 * @param tsMs a moment
	 * @param zone the time zone of the phone
	 * @return the time of day, hours:minutes:seconds, Western digits
	 */
	public static String timeOfDay(long tsMs, TimeZone zone)
	{
		TimeZone used = (zone == null) ? TimeZone.getDefault() : zone;
		long local = tsMs + used.getOffset(tsMs);
		long inDay = local % (24L * HOUR_MS);
		if (inDay < 0L)
		{
			inDay += 24L * HOUR_MS;
		}
		return String.format(Locale.US, "%02d:%02d:%02d",
			Long.valueOf(inDay / HOUR_MS),
			Long.valueOf((inDay % HOUR_MS) / MINUTE_MS),
			Long.valueOf((inDay % MINUTE_MS) / 1000L));
	}

	/** @return the time of day in the phone's own time zone */
	public static String timeOfDay(long tsMs)
	{
		return timeOfDay(tsMs, TimeZone.getDefault());
	}

	/**
	 * @param offsetMs how far into the trip
	 * @return the distance from the start of the window, as the axis shows it
	 */
	public static String offsetOf(long offsetMs)
	{
		long inSeconds = Math.max(0L, offsetMs) / 1000L;
		long minutes = inSeconds / 60L;
		long seconds = inSeconds % 60L;
		return String.format(Locale.US, "%d:%02d", Long.valueOf(minutes), Long.valueOf(seconds));
	}

	/**
	 * @param ms a length of time
	 * @return it in seconds with one decimal, as the age of a value is shown
	 */
	public static String seconds(long ms)
	{
		return String.format(Locale.US, "%.1f", Double.valueOf(ms / 1000.0));
	}

	/**
	 * @param value a reading
	 * @return it short enough for a scale: no decimals above a hundred, one below
	 */
	public static String number(double value)
	{
		if (Double.isNaN(value) || Double.isInfinite(value))
		{
			return "--";
		}
		double abs = Math.abs(value);
		if (abs >= 100.0)
		{
			return String.format(Locale.US, "%.0f", Double.valueOf(value));
		}
		if (abs >= 10.0)
		{
			return String.format(Locale.US, "%.1f", Double.valueOf(value));
		}
		return String.format(Locale.US, "%.2f", Double.valueOf(value));
	}

	/**
	 * A width for a text, measured without a phone: wide letters count more than
	 * narrow ones, which is enough to keep a label inside its strip.
	 *
	 * @param text the text
	 * @param sizePx the size of the letters in pixels
	 * @return the width in pixels
	 */
	public static float widthOf(String text, float sizePx)
	{
		if (text == null)
		{
			return 0f;
		}
		float units = 0f;
		for (int i = 0; i < text.length(); i++)
		{
			char c = text.charAt(i);
			if (c == ' ' || c == '.' || c == ':')
			{
				units += 0.35f;
			}
			else if (c >= '0' && c <= '9')
			{
				units += 0.56f;
			}
			else if (c < 128)
			{
				units += 0.6f;
			}
			else
			{
				// Arabic letters are narrower than they look
				units += 0.5f;
			}
		}
		return units * sizePx;
	}
}
