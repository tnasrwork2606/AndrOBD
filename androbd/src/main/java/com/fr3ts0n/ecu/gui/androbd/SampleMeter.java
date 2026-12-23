/*
 * Yaris Monitor - measured request rate
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.ArrayDeque;

/**
 * Measures how many answers the adapter really delivers per second, from the
 * arrival times themselves rather than from a calculation.
 */
public class SampleMeter
{
	/** window the rate is averaged over */
	public static final long WINDOW_MS = 10000L;

	private final ArrayDeque<Long> arrivals = new ArrayDeque<Long>();
	private long total;
	private long windowMs = WINDOW_MS;

	public SampleMeter()
	{
		// default window
	}

	public SampleMeter(long window)
	{
		windowMs = Math.max(1000L, window);
	}

	/**
	 * @param timestampMs arrival time of one answer
	 */
	public synchronized void add(long timestampMs)
	{
		arrivals.addLast(Long.valueOf(timestampMs));
		total++;
		trim(timestampMs);
	}

	/**
	 * @param now current time
	 * @return answers per second over the measured window
	 */
	public synchronized double perSecond(long now)
	{
		trim(now);
		if (arrivals.isEmpty())
		{
			return 0.0;
		}
		long oldest = arrivals.peekFirst().longValue();
		long span = Math.min(windowMs, Math.max(1000L, now - oldest));
		return arrivals.size() * 1000.0 / span;
	}

	public synchronized long totalCount()
	{
		return total;
	}

	public synchronized void reset()
	{
		arrivals.clear();
		total = 0;
	}

	private void trim(long now)
	{
		while (!arrivals.isEmpty() && now - arrivals.peekFirst().longValue() > windowMs)
		{
			arrivals.removeFirst();
		}
	}
}
