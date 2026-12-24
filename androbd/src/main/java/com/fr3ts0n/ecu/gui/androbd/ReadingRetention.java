/*
 * Yaris Monitor - what the 90 day cleanup has to keep
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The 90 day cleanup rolls the old readings up into one row per minute. The
 * readings around a mark are the ones he goes back to, so those stay raw: two
 * minutes before a mark and two minutes after it.
 * <p>
 * Pure Java, so the rule is checked without a phone.
 */
public final class ReadingRetention
{
	/** how much raw data around a mark is kept, on each side */
	public static final long MARK_WINDOW_MS = 2L * 60L * 1000L;

	private ReadingRetention()
	{
		// static use only
	}

	/**
	 * @param tsMs the time of the reading
	 * @param marks the times of the marks of that trip
	 * @return true when the reading is close enough to a mark to be kept raw
	 */
	/** the cleanup limit is a whole minute, so the same readings fall on the same side */
	public static final long CUTOFF_STEP_MS = 60L * 1000L;

	/**
	 * @param nowMs the moment the cleanup runs
	 * @return the oldest reading which is still kept, aligned to a full minute so the
	 *         same reading is not kept by one run and rolled up by the next
	 */
	public static long cutoffMs(long nowMs)
	{
		return (nowMs - YarisSchema.RAW_RETENTION_MS) / CUTOFF_STEP_MS * CUTOFF_STEP_MS;
	}

	public static boolean nearMark(long tsMs, long[] marks)
	{
		if (marks == null)
		{
			return false;
		}
		for (long mark : marks)
		{
			if (Math.abs(tsMs - mark) <= MARK_WINDOW_MS)
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * @param tsMs the time of the reading
	 * @param cutoffMs readings older than this are rolled up
	 * @param marks the times of the marks of that trip
	 * @return true when the raw reading has to stay
	 */
	public static boolean keepRaw(long tsMs, long cutoffMs, long[] marks)
	{
		return tsMs >= cutoffMs || nearMark(tsMs, marks);
	}
}
