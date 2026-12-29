/*
 * Yaris Monitor - one variable of a trip, ready to be drawn
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The readings of one variable of a trip, with the rules the graph needs.
 * <p>
 * Missing data is a gap, never a line across a disconnection: two readings
 * further apart than 2.5 times this variable's own normal interval, and at least
 * three seconds, belong to two different stretches. The normal interval is
 * measured from the trip's own readings, so a fast variable and a slow one are
 * judged by what they really did in this trip.
 * <p>
 * The same limit says when a value is too old to show: the value at a moment is
 * the last one at or before it, and it is shown as "--" when it is older than
 * that limit, never interpolated.
 * <p>
 * Zoomed out, every bucket of the screen keeps the smallest and the largest
 * reading in it, so a drop of a single sample never disappears.
 * <p>
 * A trip older than the raw readings has one row per minute instead: those
 * carry the smallest and the largest value of the minute, which is what the band
 * is drawn from.
 * <p>
 * Pure Java: the graph can be checked without a phone.
 */
public final class TripSeries
{
	/**
	 * His K7: a silence longer than this is always a gap, however slow the readings
	 * of that variable are.
	 */
	public static final long MAX_GAP_MS = 15000L;

	/** his K7: a gap is never shorter than this, so a fast link joins a late answer */
	public static final long MIN_GAP_MS = 3000L;

	/** a gap is this many times the variable's normal interval */
	public static final double GAP_FACTOR = 3.0;

	/** his K7: for a slow variable the cap is this many times its usual distance */
	public static final double WIDE_FACTOR = 1.5;

	/** one stored reading */
	public static final class Sample
	{
		public final long tsMs;
		public final int pid;
		public final int ofs;
		public final double value;

		public Sample(long tsMs, int pid, int ofs, double value)
		{
			this.tsMs = tsMs;
			this.pid = pid;
			this.ofs = ofs;
			this.value = value;
		}
	}

	/** one point of a variable */
	public static final class Point
	{
		public final long tsMs;
		public final double value;
		/**
		 * true for a value which was not read but worked out from readings that were
		 * taken while the car moved: it is drawn as a hollow dot, never as a curve,
		 * and it never sets the scale
		 */
		public final boolean estimated;

		public Point(long tsMs, double value)
		{
			this(tsMs, value, false);
		}

		public Point(long tsMs, double value, boolean estimated)
		{
			this.tsMs = tsMs;
			this.value = value;
			this.estimated = estimated;
		}
	}

	/** one rolled up minute: the smallest, the average and the largest value */
	public static final class Band
	{
		public final long tsMs;
		public final double min;
		public final double avg;
		public final double max;

		public Band(long tsMs, double min, double avg, double max)
		{
			this.tsMs = tsMs;
			this.min = min;
			this.avg = avg;
			this.max = max;
		}
	}

	/** what a variable was at one moment */
	public static final class ValueAt
	{
		/** false when the variable has no reading at or before that moment */
		public boolean found;
		public double value;
		public long tsMs;
		/** how old the reading is at that moment */
		public long ageMs;
		/** true when the reading is too old to be shown */
		public boolean stale;

		/** @return true when the screen shows a value */
		public boolean shows()
		{
			return found && !stale;
		}
	}

	/** the smallest and the largest reading of one column of the screen */
	public static final class Bucket
	{
		public boolean empty = true;
		public double min;
		public double max;
		public double first;
		public double last;
		public int count;

		void add(double value)
		{
			if (empty)
			{
				empty = false;
				min = value;
				max = value;
				first = value;
			}
			else
			{
				min = Math.min(min, value);
				max = Math.max(max, value);
			}
			last = value;
			count++;
		}
	}

	/** one variable of one trip */
	public static final class Variable
	{
		public final int pid;
		public final int ofs;
		public final String mnemonic;
		public final String units;
		public final List<Point> points;
		/** the per minute bands, empty when the raw readings are there */
		public final List<Band> bands;
		/** true when the points are the raw readings, false when they are the averages */
		public final boolean raw;

		Variable(int pid, int ofs, String mnemonic, String units, List<Point> points,
		         List<Band> bands, boolean raw)
		{
			this.pid = pid;
			this.ofs = ofs;
			this.mnemonic = (mnemonic == null) ? "" : mnemonic;
			this.units = (units == null) ? "" : units;
			this.points = points;
			this.bands = (bands == null) ? new ArrayList<Band>() : bands;
			this.raw = raw;
		}

		/** @return true when some of this variable is only one row per minute */
		public boolean isPerMinute()
		{
			return !bands.isEmpty();
		}

		/** @return true when the points are the raw readings of the car */
		public boolean hasRawReadings()
		{
			return raw && !points.isEmpty();
		}

		/** @return how many readings this variable has */
		public int size()
		{
			return points.size();
		}

		public long firstTsMs()
		{
			return points.isEmpty() ? 0L : points.get(0).tsMs;
		}

		public long lastTsMs()
		{
			return points.isEmpty() ? 0L : points.get(points.size() - 1).tsMs;
		}

		/**
		 * The normal time between two readings of this variable in this trip: the
		 * median of the distances between neighbouring readings, so a stop in the
		 * middle of the trip does not stretch it.
		 *
		 * @return the normal interval in ms, 0 when it cannot be measured yet
		 */
		public long normalIntervalMs()
		{
			if (points.size() < 2)
			{
				return 0L;
			}
			long[] gaps = new long[points.size() - 1];
			for (int i = 1; i < points.size(); i++)
			{
				gaps[i - 1] = points.get(i).tsMs - points.get(i - 1).tsMs;
			}
			Arrays.sort(gaps);
			return Math.max(0L, gaps[gaps.length / 2]);
		}

		/**
		 * @return the distance between two readings above which the line is broken
		 */
		public long gapMs()
		{
			/* His K7: the readings are joined up to three times the usual distance of
			   this variable in this trip, and never further than 15 seconds. The old
			   floor of three seconds is gone: on his ~4 answers/s link the usual
			   distance is about 250 ms, so that floor cut every Honda line into
			   dashes. The other side of the same rule: on a fast link a silence of
			   more than about 750 ms is a break, which is what he asked for. */
			long normal = normalIntervalMs();
			if (normal <= 0L)
			{
				// too few readings to measure it: the widest join his rule allows
				return MAX_GAP_MS;
			}
			/* His K7, in his own formula:
			   limit = max(3 s, min(3 x usual, max(15 s, 1.5 x usual)))
			   At his 0.25 s that is 3 s, so one late answer of two seconds is still
			   joined and eleven seconds is a gap; at 2 s it is 6 s; at 11 s it is
			   16.5 s; at 30 s it is 45 s. */
			long threeTimes = (long) Math.ceil(GAP_FACTOR * normal);
			long wide = Math.max(MAX_GAP_MS, (long) Math.ceil(WIDE_FACTOR * normal));
			return Math.max(MIN_GAP_MS, Math.min(threeTimes, wide));
		}

		/**
		 * The stretches of this variable inside a window. A stretch ends where the
		 * distance to the next reading is a gap. The reading just before the window
		 * and the first one after it are included, so a line enters and leaves the
		 * screen instead of starting inside it.
		 *
		 * @param fromMs start of the window
		 * @param toMs end of the window
		 * @return the stretches, each one a run of points
		 */
		public List<List<Point>> segments(long fromMs, long toMs)
		{
			List<List<Point>> stretches = new ArrayList<List<Point>>();
			if (points.isEmpty() || toMs <= fromMs)
			{
				return stretches;
			}
			int low = 0;
			for (int i = 0; i < points.size(); i++)
			{
				if (points.get(i).tsMs <= fromMs)
				{
					low = i;
				}
				else
				{
					break;
				}
			}
			int high = points.size() - 1;
			for (int i = low; i < points.size(); i++)
			{
				if (points.get(i).tsMs >= toMs)
				{
					high = i;
					break;
				}
			}
			if (points.get(high).tsMs < fromMs || points.get(low).tsMs > toMs)
			{
				return stretches;
			}
			long gap = gapMs();
			List<Point> current = null;
			Point previous = null;
			for (int i = low; i <= high; i++)
			{
				Point point = points.get(i);
				if (previous != null && point.tsMs - previous.tsMs > gap)
				{
					current = null;
				}
				if (point.estimated)
				{
					// a hollow dot is not part of the line: the line stops here and
					// starts again after it
					current = null;
					previous = point;
					continue;
				}
				if (current == null)
				{
					current = new ArrayList<Point>();
					stretches.add(current);
				}
				current.add(point);
				previous = point;
			}
			return stretches;
		}

		/**
		 * @param tsMs the moment
		 * @return the last reading at or before it, with its age and whether it is
		 *         too old to be shown
		 */
		public ValueAt valueAt(long tsMs)
		{
			ValueAt result = new ValueAt();
			Point found = null;
			int low = 0;
			int high = points.size() - 1;
			while (low <= high)
			{
				int middle = (low + high) >>> 1;
				Point point = points.get(middle);
				if (point.tsMs <= tsMs)
				{
					found = point;
					low = middle + 1;
				}
				else
				{
					high = middle - 1;
				}
			}
			if (found == null)
			{
				return result;
			}
			result.found = true;
			result.value = found.value;
			result.tsMs = found.tsMs;
			result.ageMs = Math.max(0L, tsMs - found.tsMs);
			result.stale = result.ageMs > gapMs();
			return result;
		}

		/**
		 * The screen columns of a window: each bucket keeps the smallest and the
		 * largest reading in it, so a single low sample still shows.
		 *
		 * @param fromMs start of the window
		 * @param toMs end of the window
		 * @param buckets number of columns
		 * @return one bucket per column, empty where there is no reading
		 */
		public List<Bucket> buckets(long fromMs, long toMs, int buckets)
		{
			List<Bucket> result = new ArrayList<Bucket>(buckets);
			for (int i = 0; i < buckets; i++)
			{
				result.add(new Bucket());
			}
			if (buckets <= 0 || toMs <= fromMs)
			{
				return result;
			}
			double width = (double) (toMs - fromMs) / buckets;
			for (Point point : points)
			{
				if (point.tsMs < fromMs || point.tsMs > toMs)
				{
					continue;
				}
				if (point.estimated)
				{
					// the columns are the readings; an estimate is not one of them
					continue;
				}
				int index = (int) ((point.tsMs - fromMs) / width);
				if (index < 0)
				{
					index = 0;
				}
				if (index >= buckets)
				{
					index = buckets - 1;
				}
				result.get(index).add(point.value);
			}
			return result;
		}
	}

	private TripSeries()
	{
		// static use only
	}

	/**
	 * Build the variables of a trip from its stored readings, in one pass over
	 * the readings.
	 *
	 * @param samples every reading of the trip
	 * @param names   the names of the variables, by pid and offset
	 * @return one variable per PID and offset which has readings
	 */
	public static List<Variable> build(List<Sample> samples, PidNames names)
	{
		List<Variable> variables = new ArrayList<Variable>();
		if (samples == null || samples.isEmpty())
		{
			return variables;
		}
		Map<Integer, List<Point>> byKey = new LinkedHashMap<Integer, List<Point>>();
		for (Sample sample : samples)
		{
			int key = (sample.pid << 8) | (sample.ofs & 0xFF);
			List<Point> points = byKey.get(Integer.valueOf(key));
			if (points == null)
			{
				points = new ArrayList<Point>();
				byKey.put(Integer.valueOf(key), points);
			}
			points.add(new Point(sample.tsMs, sample.value));
		}
		for (Map.Entry<Integer, List<Point>> entry : byKey.entrySet())
		{
			int key = entry.getKey().intValue();
			int pid = key >> 8;
			int ofs = key & 0xFF;
			variables.add(new Variable(pid, ofs,
				names == null ? "" : names.mnemonicOf(pid, ofs),
				names == null ? "" : names.unitsOf(pid, ofs),
				entry.getValue(), null, true));
		}
		return variables;
	}

	/**
	 * @return a variable built from points which are already paired, for a
	 *         calculated value which has no readings of its own
	 */
	public static Variable variable(int pid, int ofs, String mnemonic, String units,
	                                List<Point> points)
	{
		return new Variable(pid, ofs, mnemonic, units, points, null, true);
	}

	/**
	 * A variable which has its raw readings around the moments of the trip and
	 * only minutes everywhere else: the line is drawn where the readings are and
	 * the band where only the minutes are left.
	 *
	 * @param variable the variable built from the raw readings
	 * @param bands the minutes which have no raw readings
	 * @return the same variable with those minutes added
	 */
	public static Variable withBands(Variable variable, List<Band> bands)
	{
		return new Variable(variable.pid, variable.ofs, variable.mnemonic,
			variable.units, variable.points, bands, variable.raw);
	}

	/**
	 * @return a variable which only has one row per minute, drawn as a band
	 */
	public static Variable perMinute(int pid, int ofs, String mnemonic, String units,
	                                 List<Point> averages, List<Band> bands)
	{
		return new Variable(pid, ofs, mnemonic, units, averages, bands, false);
	}

	/** the names of a variable, so the graph does not depend on the screens */
	public interface PidNames
	{
		/**
		 * @param pid the PID code
		 * @param ofs the offset inside the answer
		 * @return the short name, for the axis of a strip
		 */
		String mnemonicOf(int pid, int ofs);

		/**
		 * @param pid the PID code
		 * @param ofs the offset inside the answer
		 * @return the units of the value
		 */
		String unitsOf(int pid, int ofs);
	}
}
