/*
 * Yaris Monitor - one variable of a trip, ready to be drawn
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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
 * Pure Java: the graph can be checked without a phone.
 */
public final class TripSeries
{
	/** a gap is at least this long, whatever the variable's interval is */
	public static final long MIN_GAP_MS = 3000L;

	/** a gap is this many times the variable's normal interval */
	public static final double GAP_FACTOR = 2.5;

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

		public Point(long tsMs, double value)
		{
			this.tsMs = tsMs;
			this.value = value;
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

		Variable(int pid, int ofs, String mnemonic, String units, List<Point> points)
		{
			this.pid = pid;
			this.ofs = ofs;
			this.mnemonic = (mnemonic == null) ? "" : mnemonic;
			this.units = (units == null) ? "" : units;
			this.points = points;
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
			long median = gaps[gaps.length / 2];
			return Math.max(0L, median);
		}

		/**
		 * @return the distance between two readings above which the line is broken
		 */
		public long gapMs()
		{
			long normal = normalIntervalMs();
			long limit = (long) Math.ceil(GAP_FACTOR * normal);
			return Math.max(MIN_GAP_MS, limit);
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
			if (points.isEmpty())
			{
				return stretches;
			}
			if (toMs <= fromMs)
			{
				return stretches;
			}
			// the last reading at or before the window, so a line enters the screen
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
			// the first reading at or after the end of the window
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
				// no reading is anywhere near this window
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
					// a gap: the next reading starts a new stretch
					current = null;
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

	/**
	 * @return a variable built from points which are already paired, for a
	 *         calculated value which has no readings of its own
	 */
	public static Variable variable(int pid, int ofs, String mnemonic, String units,
	                                List<Point> points)
	{
		return new Variable(pid, ofs, mnemonic, units, points);
	}

	private TripSeries()
	{
		// static use only
	}

	/**
	 * Build the variables of a trip from its stored readings.
	 *
	 * @param samples every reading of the trip
	 * @param names   the names of the variables, by pid and offset
	 * @return one variable per PID and offset which has readings, in the order of
	 *         the names it was given
	 */
	public static List<Variable> build(List<Sample> samples, PidNames names)
	{
		List<Variable> variables = new ArrayList<Variable>();
		if (samples == null || samples.isEmpty())
		{
			return variables;
		}
		List<int[]> keys = new ArrayList<int[]>();
		for (Sample sample : samples)
		{
			int[] key = new int[]{sample.pid, sample.ofs};
			boolean known = false;
			for (int[] seen : keys)
			{
				if (seen[0] == key[0] && seen[1] == key[1])
				{
					known = true;
					break;
				}
			}
			if (!known)
			{
				keys.add(key);
			}
		}
		for (int[] key : keys)
		{
			List<Point> points = new ArrayList<Point>();
			for (Sample sample : samples)
			{
				if (sample.pid == key[0] && sample.ofs == key[1])
				{
					points.add(new Point(sample.tsMs, sample.value));
				}
			}
			variables.add(new Variable(key[0], key[1],
				names == null ? "" : names.mnemonicOf(key[0], key[1]),
				names == null ? "" : names.unitsOf(key[0], key[1]),
				points));
		}
		return variables;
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
