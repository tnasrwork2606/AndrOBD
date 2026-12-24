/*
 * Yaris Monitor - the per minute rows of a trip, as the graph draws them
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An old trip keeps its whole graph. The ninety day cleanup keeps the raw
 * readings around a moment and rolls the rest into one row per minute, so one
 * variable can have both: the raw readings near the moment and only the minutes
 * everywhere else. The minutes are drawn as the smallest and largest value of
 * each minute with the average on top, so a minute which still has its raw
 * readings is never drawn twice.
 */
public final class TripMinutes
{
	/** one minute, in milliseconds */
	private static final long MINUTE_MS = 60000L;

	/** where the names of a variable come from */
	public interface Names
	{
		/**
		 * @param pid the PID of the variable
		 * @return the name the screen shows
		 */
		String nameOf(int pid);

		/**
		 * @param pid the PID of the variable
		 * @return the unit the screen shows
		 */
		String unitsOf(int pid);
	}

	private TripMinutes()
	{
		// static use only
	}

	/**
	 * Add the minutes to the variables of a trip: a variable which has no raw
	 * readings is drawn from its minutes alone, and a variable which has raw
	 * readings only around a moment keeps its line there and gets the minutes
	 * everywhere else.
	 *
	 * @param rows the rolled up rows of the trip
	 * @param raw the variables built from the raw readings
	 * @param names where the names of a variable come from
	 * @return the variables of the whole trip: the raw ones, with the minutes
	 *         added where they have none
	 */
	public static List<TripSeries.Variable> merge(List<TripStore.MinuteRow> rows,
	                                              List<TripSeries.Variable> raw,
	                                              Names names)
	{
		List<TripSeries.Variable> variables = new ArrayList<TripSeries.Variable>();
		if (raw != null)
		{
			variables.addAll(raw);
		}
		if (rows == null || rows.isEmpty())
		{
			return variables;
		}
		Map<Integer, List<TripStore.MinuteRow>> byKey =
			new LinkedHashMap<Integer, List<TripStore.MinuteRow>>();
		for (TripStore.MinuteRow row : rows)
		{
			int key = (row.pid << 8) | (row.ofs & 0xFF);
			Integer boxed = Integer.valueOf(key);
			List<TripStore.MinuteRow> list = byKey.get(boxed);
			if (list == null)
			{
				list = new ArrayList<TripStore.MinuteRow>();
				byKey.put(boxed, list);
			}
			list.add(row);
		}
		for (Map.Entry<Integer, List<TripStore.MinuteRow>> entry : byKey.entrySet())
		{
			int key = entry.getKey().intValue();
			int pid = key >> 8;
			int ofs = key & 0xFF;
			int index = indexOf(variables, pid, ofs);
			TripSeries.Variable variable = (index < 0) ? null : variables.get(index);
			Set<Long> covered = coveredMinutes(variable);
			List<TripSeries.Point> averages = new ArrayList<TripSeries.Point>();
			List<TripSeries.Band> bands = new ArrayList<TripSeries.Band>();
			for (TripStore.MinuteRow row : entry.getValue())
			{
				if (covered.contains(Long.valueOf(row.minuteMs / MINUTE_MS)))
				{
					// the raw readings of this minute are still there
					continue;
				}
				// the middle of the minute
				long middle = row.minuteMs + MINUTE_MS / 2L;
				averages.add(new TripSeries.Point(middle, row.avg));
				bands.add(new TripSeries.Band(middle, row.min, row.avg, row.max));
			}
			if (bands.isEmpty())
			{
				continue;
			}
			if (variable == null)
			{
				variables.add(TripSeries.perMinute(pid, ofs, names.nameOf(pid),
					names.unitsOf(pid), averages, bands));
			}
			else
			{
				// the line where the readings are, the band where only minutes are
				variables.set(index, TripSeries.withBands(variable, bands));
			}
		}
		return variables;
	}

	/**
	 * @param variable a variable of the trip, or null
	 * @return the minutes which still have raw readings
	 */
	private static Set<Long> coveredMinutes(TripSeries.Variable variable)
	{
		Set<Long> covered = new HashSet<Long>();
		if (variable == null || !variable.hasRawReadings())
		{
			return covered;
		}
		for (TripSeries.Point point : variable.points)
		{
			covered.add(Long.valueOf(point.tsMs / MINUTE_MS));
		}
		return covered;
	}

	/**
	 * @param variables the variables of the trip
	 * @param pid the PID to look for
	 * @param ofs the offset inside the answer
	 * @return where that variable is, or -1 when it is not there
	 */
	private static int indexOf(List<TripSeries.Variable> variables, int pid, int ofs)
	{
		for (int i = 0; i < variables.size(); i++)
		{
			TripSeries.Variable variable = variables.get(i);
			if (variable.pid == pid && variable.ofs == ofs)
			{
				return i;
			}
		}
		return -1;
	}
}
