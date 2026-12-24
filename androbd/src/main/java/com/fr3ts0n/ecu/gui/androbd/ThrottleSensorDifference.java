/*
 * Yaris Monitor - the difference between the two throttle sensors
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.ArrayList;
import java.util.List;

/**
 * The calculated variable of the graph: the difference between the two throttle
 * sensors, (TP_B% x 0.8 - TP%) x 0.05, in volts.
 * <p>
 * The two readings have to belong to the same moment, so a pair is only used
 * when they arrived within half a second of each other; a pair with a side
 * missing is no value at all, never a guess.
 * <p>
 * Display only: it is drawn in the graph and nothing watches it.
 * <p>
 * Pure Java, checked without a phone.
 */
public final class ThrottleSensorDifference
{
	/** the first throttle sensor */
	public static final int PID_TP = 0x11;
	/** the second throttle sensor */
	public static final int PID_TP_B = 0x47;

	/** two readings further apart than this are not the same moment */
	public static final long PAIR_WINDOW_MS = 500L;

	/** the id of the calculated variable, which is not a reading of the car */
	public static final int SYNTHETIC_PID = -1;

	/** the name the graph shows for it */
	public static final String LABEL = "فرق حساسات الخانق";

	private ThrottleSensorDifference()
	{
		// static use only
	}

	/**
	 * @param tpPct the first sensor, percent
	 * @param tpBPct the second sensor, percent
	 * @return the difference in volts
	 */
	public static double volts(double tpPct, double tpBPct)
	{
		return (tpBPct * 0.8 - tpPct) * 0.05;
	}

	/**
	 * @param tpPct the first sensor, percent
	 * @param tpTsMs when it was read
	 * @param tpBPct the second sensor, percent
	 * @param tpBTsMs when it was read
	 * @return the difference in volts, or NaN when a side is missing or the two
	 *         readings are too far apart
	 */
	public static double volts(double tpPct, long tpTsMs, double tpBPct, long tpBTsMs)
	{
		if (Double.isNaN(tpPct) || Double.isNaN(tpBPct))
		{
			return Double.NaN;
		}
		if (Math.abs(tpBTsMs - tpTsMs) > PAIR_WINDOW_MS)
		{
			return Double.NaN;
		}
		return volts(tpPct, tpBPct);
	}

	/**
	 * Pair the two sensors into the series the graph draws. A pair is used once:
	 * the first unused reading of the other sensor within the window, and the
	 * point is placed at the later of the two times, because only then is the
	 * value known.
	 *
	 * @param tp the first sensor's series
	 * @param tpB the second sensor's series
	 * @return the series of the difference, empty when there is nothing to pair
	 */
	public static TripSeries.Variable series(TripSeries.Variable tp, TripSeries.Variable tpB)
	{
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		if (tp != null && tpB != null && !tp.points.isEmpty() && !tpB.points.isEmpty())
		{
			boolean[] used = new boolean[tpB.points.size()];
			for (TripSeries.Point first : tp.points)
			{
				int match = -1;
				long best = Long.MAX_VALUE;
				for (int i = 0; i < tpB.points.size(); i++)
				{
					if (used[i])
					{
						continue;
					}
					TripSeries.Point second = tpB.points.get(i);
					long distance = Math.abs(second.tsMs - first.tsMs);
					if (distance <= PAIR_WINDOW_MS && distance < best)
					{
						best = distance;
						match = i;
					}
				}
				if (match < 0)
				{
					continue;
				}
				used[match] = true;
				TripSeries.Point second = tpB.points.get(match);
				points.add(new TripSeries.Point(Math.max(first.tsMs, second.tsMs),
					volts(first.value, second.value)));
			}
		}
		return TripSeries.variable(SYNTHETIC_PID, 0, "ΔTP", "V", points);
	}
}
