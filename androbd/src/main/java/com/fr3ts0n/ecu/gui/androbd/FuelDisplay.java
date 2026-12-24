/*
 * Yaris Monitor - how fuel use is written
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The consumption shown while driving: the current burn, not the trip average.
 * <p>
 * Litres per hour divided by the speed and multiplied by a hundred, smoothed
 * over about three seconds, so a single reading cannot make the number jump.
 * Under five kilometres an hour it is litres per hour, and during a fuel cut it
 * is zero. When the air flow or the speed is missing the reading is missing too.
 * Plain Java, so all of this can be tested without a phone.
 */
public final class FuelDisplay
{
	/** below this speed the consumption is shown per hour */
	public static final double STATIONARY_KMH = 5.0;
	/** how long a reading counts towards the smoothed number */
	public static final long WINDOW_MS = 3000L;
	/** unit of a moving car */
	public static final String UNIT_PER_100KM = "L/100km";
	/** unit of a standing car */
	public static final String UNIT_PER_HOUR = "L/h";

	/** what to write under the number */
	public static final class Reading
	{
		public final double value;
		public final String unit;
		public final boolean perHour;

		Reading(double value, String unit, boolean perHour)
		{
			this.value = value;
			this.unit = unit;
			this.perHour = perHour;
		}
	}

	private FuelDisplay()
	{
		// static use only
	}

	/**
	 * The current consumption over the last three seconds. Feed it the air flow
	 * and the speed as they arrive, and ask it for the number to show.
	 */
	public static final class Meter
	{
		private static final int CAPACITY = 96;

		private final long[] times = new long[CAPACITY];
		private final double[] litres = new double[CAPACITY];
		private final double[] speeds = new double[CAPACITY];
		private int count;
		private int oldest;

		/** forget everything, for a new connection or a new trip */
		public void reset()
		{
			count = 0;
			oldest = 0;
		}

		/**
		 * @param nowMs current elapsed time
		 * @param litresPerHour the current burn, NaN when it is not known
		 * @param speedKmh the current speed, NaN when it is not known
		 */
		public void add(long nowMs, double litresPerHour, double speedKmh)
		{
			if (Double.isNaN(litresPerHour) || Double.isNaN(speedKmh)
				|| Double.isInfinite(litresPerHour) || Double.isInfinite(speedKmh))
			{
				// a missing reading is not a zero, so nothing is added
				return;
			}
			int slot;
			if (count < CAPACITY)
			{
				slot = (oldest + count) % CAPACITY;
				count++;
			}
			else
			{
				slot = oldest;
				oldest = (oldest + 1) % CAPACITY;
			}
			times[slot] = nowMs;
			litres[slot] = litresPerHour;
			speeds[slot] = speedKmh;
		}

		/**
		 * @param nowMs current elapsed time
		 * @param fuelCut true when a deceleration fuel cut is detected
		 * @return the number and unit to show, with a NaN value when nothing is known
		 */
		public Reading current(long nowMs, boolean fuelCut)
		{
			purge(nowMs);
			double meanSpeed = mean(speeds);
			boolean standing = Double.isNaN(meanSpeed) || meanSpeed < STATIONARY_KMH;
			String unit = standing ? UNIT_PER_HOUR : UNIT_PER_100KM;
			// with nothing fresh there is nothing to say, not even a cut: a
			// connection that dropped during a cut must not keep showing 0.0
			if (count == 0)
			{
				return new Reading(Double.NaN, unit, standing);
			}
			if (fuelCut)
			{
				return new Reading(0.0, unit, standing);
			}
			double meanLitres = mean(litres);
			if (Double.isNaN(meanLitres))
			{
				return new Reading(Double.NaN, unit, standing);
			}
			if (standing)
			{
				return new Reading(meanLitres, UNIT_PER_HOUR, true);
			}
			return new Reading(meanLitres / meanSpeed * 100.0, UNIT_PER_100KM, false);
		}

		/** @return how many readings are inside the window */
		public int size()
		{
			return count;
		}

		private void purge(long nowMs)
		{
			while (count > 0)
			{
				long age = nowMs - times[oldest];
				if (age >= 0L && age <= WINDOW_MS)
				{
					break;
				}
				oldest = (oldest + 1) % CAPACITY;
				count--;
			}
		}

		private double mean(double[] values)
		{
			if (count == 0)
			{
				return Double.NaN;
			}
			double sum = 0.0;
			for (int i = 0; i < count; i++)
			{
				sum += values[(oldest + i) % CAPACITY];
			}
			return sum / count;
		}
	}
}
