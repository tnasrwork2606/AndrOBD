/*
 * Yaris Monitor - how a duration and a total are written
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.Locale;

/**
 * The small number formats the trip list uses. Plain Java, so the wording can be
 * tested without a phone.
 */
public final class TripFormat
{
	/** under this a trip is shown in seconds, because "0 min" says nothing */
	public static final long ONE_MINUTE_MS = 60000L;

	private TripFormat()
	{
		// static use only
	}

	/**
	 * @param durationMs the trip length
	 * @return seconds under a minute, minutes under an hour, then hours and minutes
	 */
	public static String duration(long durationMs)
	{
		long millis = Math.max(0L, durationMs);
		if (millis < ONE_MINUTE_MS)
		{
			long seconds = millis / 1000L;
			return String.format(Locale.getDefault(), "%d s", Long.valueOf(seconds));
		}
		long minutes = millis / ONE_MINUTE_MS;
		long hours = minutes / 60L;
		long rest = minutes % 60L;
		if (hours > 0)
		{
			return String.format(Locale.getDefault(), "%d:%02d", Long.valueOf(hours),
				Long.valueOf(rest));
		}
		return String.format(Locale.getDefault(), "%d min", Long.valueOf(minutes));
	}
}
