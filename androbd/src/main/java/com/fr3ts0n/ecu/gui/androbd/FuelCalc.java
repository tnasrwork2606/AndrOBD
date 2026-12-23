/*
 * Yaris Monitor - fuel estimation from mass air flow
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Fuel estimation from MAF. Every value produced here is an estimate and is
 * labelled as one wherever it is shown.
 * <p>
 * litres per hour = MAF in g/s * 3600 / (14.7 * 745)
 */
public final class FuelCalc
{
	/** stoichiometric air fuel ratio of petrol */
	public static final double STOICH_AFR_PETROL = 14.7;
	/** density of petrol in g per litre */
	public static final double PETROL_DENSITY_G_PER_L = 745.0;

	private FuelCalc()
	{
		// static use only
	}

	/**
	 * @param mafGps mass air flow in g/s
	 * @return estimated litres per hour, 0 for no flow
	 */
	public static double litresPerHour(double mafGps)
	{
		if (!(mafGps > 0.0))
		{
			return 0.0;
		}
		return mafGps * 3600.0 / (STOICH_AFR_PETROL * PETROL_DENSITY_G_PER_L);
	}

	/**
	 * @param litresPerHour fuel rate
	 * @param speedKmh current speed
	 * @return litres per 100 km, or NaN when the car is not moving
	 */
	public static double litresPer100Km(double litresPerHour, double speedKmh)
	{
		if (!(speedKmh > 1.0) || litresPerHour < 0.0)
		{
			return Double.NaN;
		}
		return litresPerHour * 100.0 / speedKmh;
	}

	/**
	 * deceleration fuel cut, only when the data clearly shows it: closed
	 * throttle, still rolling, engine turning
	 *
	 * @param speedKmh current speed
	 * @param throttlePct throttle position in percent
	 * @param rpm engine speed
	 * @return true when fuel can be treated as zero
	 */
	public static boolean isFuelCut(double speedKmh, double throttlePct, double rpm)
	{
		return speedKmh > 10.0 && throttlePct <= 1.5 && rpm > 1200.0;
	}

	/**
	 * integrate a rate given in units per hour over one interval
	 *
	 * @param previousRate rate at the start of the interval
	 * @param currentRate rate at the end of the interval
	 * @param deltaMs length of the interval
	 * @return the amount accumulated in the interval
	 */
	public static double integratePerHour(double previousRate, double currentRate, double deltaMs)
	{
		if (deltaMs <= 0.0)
		{
			return 0.0;
		}
		return (previousRate + currentRate) / 2.0 * (deltaMs / 3600000.0);
	}

	/**
	 * @param litres total litres used
	 * @param distanceKm total distance
	 * @return average litres per 100 km, or NaN without distance
	 */
	public static double averageLitresPer100Km(double litres, double distanceKm)
	{
		if (!(distanceKm > 0.0) || litres < 0.0)
		{
			return Double.NaN;
		}
		return litres * 100.0 / distanceKm;
	}
}
