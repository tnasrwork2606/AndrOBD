/*
 * Yaris Monitor - the freshest readings the app already received
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The last value of every PID the recorder saw, with the time it arrived.
 * <p>
 * The cockpit screens only read here. Nothing in this class sends a request,
 * changes a service or touches the connection, so opening, closing or swiping a
 * screen cannot disturb the recording.
 */
public final class LiveValues
{
	/** a reading older than this is not shown as live any more */
	public static final long MAX_AGE_MS = 3000L;

	private static final class Sample
	{
		final double value;
		final long timestampMs;

		Sample(double value, long timestampMs)
		{
			this.value = value;
			this.timestampMs = timestampMs;
		}
	}

	private static final ConcurrentHashMap<Integer, Sample> VALUES =
		new ConcurrentHashMap<Integer, Sample>();

	private LiveValues()
	{
		// static use only
	}

	/**
	 * @param pid the PID
	 * @param value the metric value that just arrived
	 * @param timestampMs when it arrived
	 */
	public static void put(int pid, double value, long timestampMs)
	{
		VALUES.put(Integer.valueOf(pid), new Sample(value, timestampMs));
	}

	/**
	 * @param pid the PID
	 * @param now current time
	 * @return the value, or NaN when it is missing or too old to be called live
	 */
	public static double value(int pid, long now)
	{
		Sample sample = VALUES.get(Integer.valueOf(pid));
		if (sample == null || now - sample.timestampMs > MAX_AGE_MS)
		{
			return Double.NaN;
		}
		return sample.value;
	}

	/**
	 * @param pid the PID
	 * @param now current time
	 * @return when the value arrived, or -1 when there is none
	 */
	public static long timestamp(int pid, long now)
	{
		Sample sample = VALUES.get(Integer.valueOf(pid));
		return sample == null ? -1L : sample.timestampMs;
	}

	/** forget every reading, for a new connection */
	public static void clear()
	{
		VALUES.clear();
	}
}
