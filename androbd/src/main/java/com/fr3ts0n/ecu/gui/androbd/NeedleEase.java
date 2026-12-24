/*
 * Yaris Monitor - easing between two real readings
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * A needle may move smoothly between two readings, but never further than the
 * newer reading and never longer than a third of a second. There is no
 * prediction: the value the number shows is the last real one.
 */
public final class NeedleEase
{
	/** the longest an ease may take */
	public static final long MAX_DURATION_MS = 300L;

	private NeedleEase()
	{
		// static use only
	}

	/**
	 * @param from the angle of the previous reading
	 * @param to the angle of the newest reading
	 * @param elapsedMs how long the ease has been running
	 * @return the angle to draw now
	 */
	public static float angle(float from, float to, long elapsedMs)
	{
		if (elapsedMs <= 0L)
		{
			return from;
		}
		if (elapsedMs >= MAX_DURATION_MS)
		{
			return to;
		}
		float fraction = elapsedMs / (float) MAX_DURATION_MS;
		return from + (to - from) * fraction;
	}

	/**
	 * @param elapsedMs how long the ease has been running
	 * @return true while the needle still has to move
	 */
	public static boolean isRunning(long elapsedMs)
	{
		return elapsedMs < MAX_DURATION_MS;
	}
}
