/*
 * Yaris Monitor - fuel calibration between two full tanks
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Compares the fuel actually put in between two full tanks with the estimate
 * the app produced for the same distance. The correction factor is only ever
 * suggested; it is applied after the user confirms it, and the uncorrected
 * estimate is always kept next to it.
 */
public final class FuelCalibration
{
	/** factors outside this range mean something is wrong, not that fuel drifted */
	public static final double MIN_FACTOR = 0.5;
	public static final double MAX_FACTOR = 2.0;
	/** a difference below this is not worth a correction */
	public static final double NEGLIGIBLE_DIFFERENCE = 0.02;

	private FuelCalibration()
	{
		// static use only
	}

	/**
	 * @param actualLitres litres between two full tanks
	 * @param estimatedLitres litres the app estimated for the same distance
	 * @return factor to apply to estimates, or NaN when no factor can be suggested
	 */
	public static double suggestFactor(double actualLitres, double estimatedLitres)
	{
		if (!(actualLitres > 0.0) || !(estimatedLitres > 0.0))
		{
			return Double.NaN;
		}
		double factor = actualLitres / estimatedLitres;
		if (factor < MIN_FACTOR || factor > MAX_FACTOR)
		{
			return Double.NaN;
		}
		return factor;
	}

	/**
	 * @param factor suggested factor
	 * @return true when the difference is too small to be worth applying
	 */
	public static boolean isNegligible(double factor)
	{
		return Double.isNaN(factor) || Math.abs(factor - 1.0) < NEGLIGIBLE_DIFFERENCE;
	}

	/**
	 * Litres put in between two full tanks. Partial fills in between count too,
	 * only the two ends have to be full tanks.
	 *
	 * @param fills all fills, any order
	 * @param fromTs timestamp of the earlier full tank
	 * @param toTs timestamp of the later full tank
	 * @return litres filled after the earlier tank up to and including the later one
	 */
	public static double actualLitresBetween(java.util.List<FuelFill> fills, long fromTs, long toTs)
	{
		if (fills == null)
		{
			return 0.0;
		}
		double litres = 0.0;
		for (FuelFill fill : fills)
		{
			if (fill != null && fill.tsMs > fromTs && fill.tsMs <= toTs && fill.litres > 0.0)
			{
				litres += fill.litres;
			}
		}
		return litres;
	}

	/**
	 * The fills that lie between two full tanks, both ends included. This is the
	 * selection the app uses before it sums litres or reads odometers, so a test
	 * can feed it the same rows the database returns.
	 *
	 * @param fills all fills, any order
	 * @param fromTs timestamp of the earlier full tank
	 * @param toTs timestamp of the later full tank
	 * @return the fills from the earlier tank up to and including the later one
	 */
	public static java.util.List<FuelFill> selectBetween(java.util.List<FuelFill> fills,
	                                                     long fromTs, long toTs)
	{
		java.util.List<FuelFill> selected = new java.util.ArrayList<FuelFill>();
		if (fills == null)
		{
			return selected;
		}
		for (FuelFill fill : fills)
		{
			if (fill != null && fill.tsMs >= fromTs && fill.tsMs <= toTs)
			{
				selected.add(fill);
			}
		}
		return selected;
	}

	/**
	 * Distance covered between two full tanks according to the odometer, when
	 * both tanks have one.
	 *
	 * @param fills all fills, any order
	 * @param fromTs timestamp of the earlier full tank
	 * @param toTs timestamp of the later full tank
	 * @return the odometer difference in km, or NaN when it cannot be known
	 */
	public static double odometerDelta(java.util.List<FuelFill> fills, long fromTs, long toTs)
	{
		if (fills == null)
		{
			return Double.NaN;
		}
		double first = Double.NaN;
		double last = Double.NaN;
		long firstTs = Long.MAX_VALUE;
		long lastTs = Long.MIN_VALUE;
		for (FuelFill fill : fills)
		{
			if (fill == null || fill.tsMs < fromTs || fill.tsMs > toTs
				|| Double.isNaN(fill.odometerKm))
			{
				continue;
			}
			if (fill.tsMs < firstTs)
			{
				firstTs = fill.tsMs;
				first = fill.odometerKm;
			}
			if (fill.tsMs > lastTs)
			{
				lastTs = fill.tsMs;
				last = fill.odometerKm;
			}
		}
		if (Double.isNaN(first) || Double.isNaN(last) || !(last > first))
		{
			return Double.NaN;
		}
		return last - first;
	}

	/**
	 * Trips can be missing when the app was closed or the adapter was not
	 * connected, which makes the estimate smaller than reality. When both tanks
	 * have an odometer reading, the recorded distance is compared with it.
	 *
	 * @param estimatedLitres litres the app estimated
	 * @param distanceKm distance recorded
	 * @param tripCount trips recorded
	 * @param odometerDeltaKm distance the odometer says, NaN when unknown
	 * @return true when the user should be warned that trips are missing
	 */
	public static boolean tripsMayBeMissing(double estimatedLitres, double distanceKm,
	                                        int tripCount, double odometerDeltaKm)
	{
		if (tripCount <= 0 || !(estimatedLitres > 0.0))
		{
			return true;
		}
		if (odometerDeltaKm > 0.5)
		{
			// more than five percent of the distance is missing from the trips
			return distanceKm < odometerDeltaKm * 0.95;
		}
		return !(distanceKm > 0.5);
	}

	/**
	 * @param estimated litres estimated
	 * @param factor factor to apply
	 * @return corrected litres, or the estimate when no factor applies
	 */
	public static double applyFactor(double estimated, double factor)
	{
		if (Double.isNaN(factor) || factor <= 0.0)
		{
			return estimated;
		}
		return estimated * factor;
	}
}
