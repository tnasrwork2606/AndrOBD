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
	 * Trips can be missing when the app was closed or the adapter was not
	 * connected, which makes the estimate smaller than reality.
	 *
	 * @param estimatedLitres litres the app estimated
	 * @param distanceKm distance recorded
	 * @param tripCount trips recorded
	 * @return true when the user should be warned that trips are missing
	 */
	public static boolean tripsMayBeMissing(double estimatedLitres, double distanceKm, int tripCount)
	{
		return tripCount <= 0 || !(distanceKm > 0.5) || !(estimatedLitres > 0.0);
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
