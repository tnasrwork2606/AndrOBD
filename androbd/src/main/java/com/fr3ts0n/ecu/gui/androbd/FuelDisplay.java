/*
 * Yaris Monitor - how fuel use is written
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * L/100 km while the car moves, L/h when it stands, and 0.0 during a fuel cut.
 * Plain Java, so the switch can be tested without a phone.
 */
public final class FuelDisplay
{
	/** below this speed the consumption is shown per hour */
	public static final double STATIONARY_KMH = 5.0;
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
	 * @param litresPer100Km the trip consumption, NaN when there is none
	 * @param litresPerHour the current burn rate, NaN when there is none
	 * @param speedKmh the current speed, NaN when there is none
	 * @param fuelCut true when a deceleration fuel cut is detected
	 * @return the number and the unit to show
	 */
	public static Reading consumption(double litresPer100Km, double litresPerHour,
	                                  double speedKmh, boolean fuelCut)
	{
		boolean standing = Double.isNaN(speedKmh) || speedKmh < STATIONARY_KMH;
		if (fuelCut)
		{
			return new Reading(0.0, standing ? UNIT_PER_HOUR : UNIT_PER_100KM, standing);
		}
		if (standing)
		{
			return new Reading(litresPerHour, UNIT_PER_HOUR, true);
		}
		return new Reading(litresPer100Km, UNIT_PER_100KM, false);
	}
}
