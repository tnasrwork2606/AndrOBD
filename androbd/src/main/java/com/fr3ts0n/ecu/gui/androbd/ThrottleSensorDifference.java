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
 * The two sensors are not read at the same moment, so a pair is only used when
 * the throttle was not moving while it was read: the TP readings just before and
 * just after the TP_B reading have to differ by two points or less. A pair taken
 * while the throttle moves is no value at all, never a guess, which is what made
 * the graph show peaks that the car never had.
 * <p>
 * One pass over both lists, so a two hour trip is built off the screen thread
 * without walking the whole list once per point.
 * <p>
 * Display only: it is drawn in the graph and nothing watches it.
 */
public final class ThrottleSensorDifference
{
	/** the first throttle sensor */
	public static final int PID_TP = 0x11;
	/** the second throttle sensor */
	public static final int PID_TP_B = 0x47;

	/** two readings further apart than this are not the same moment */
	public static final long PAIR_WINDOW_MS = 500L;

	/** the throttle counts as steady when it moves by this much or less, percent */
	public static final double STEADY_PCT = 2.0;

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
	 * Pair the two sensors into the series the graph draws, in one pass.
	 * <p>
	 * A pair is used when the throttle was steady across the second sensor's
	 * reading: the first sensor just before it and just after it differ by
	 * {@link #STEADY_PCT} or less. The point is placed at the later of the two
	 * times, because only then is the value known.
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
			List<TripSeries.Point> first = tp.points;
			int index = -1;
			for (TripSeries.Point second : tpB.points)
			{
				// advance to the last first-sensor reading at or before this one
				while (index + 1 < first.size()
					&& first.get(index + 1).tsMs <= second.tsMs)
				{
					index++;
				}
				if (index < 0 || index + 1 >= first.size())
				{
					// there is no reading on both sides of it: no value
					continue;
				}
				TripSeries.Point before = first.get(index);
				TripSeries.Point after = first.get(index + 1);
				boolean moving = Math.abs(after.value - before.value) > STEADY_PCT;
				TripSeries.Point nearest =
					(second.tsMs - before.tsMs <= after.tsMs - second.tsMs) ? before : after;
				if (Math.abs(nearest.tsMs - second.tsMs) > PAIR_WINDOW_MS)
				{
					continue;
				}
				// a pair read while the throttle moved is kept as an estimate: the
				// graph shows it as a hollow dot, so the driver sees where a value is
				// missing instead of a hole in the line with no reason given
				points.add(new TripSeries.Point(Math.max(nearest.tsMs, second.tsMs),
					volts(nearest.value, second.value), moving));
			}
		}
		return TripSeries.variable(SYNTHETIC_PID, 0, "ΔTP", "V", points);
	}
}
