/*
 * Yaris Monitor - one fill up
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * One fuel fill as it is kept in the database. Plain data, so the calibration
 * rules can be tested without Android.
 */
public class FuelFill
{
	public long id;
	public long tsMs;
	public double litres;
	public boolean fullTank;
	/** odometer reading in km, NaN when it was not entered */
	public double odometerKm = Double.NaN;

	public FuelFill()
	{
		// empty
	}

	public FuelFill(long timestampMs, double litres, boolean fullTank, double odometerKm)
	{
		this.tsMs = timestampMs;
		this.litres = litres;
		this.fullTank = fullTank;
		this.odometerKm = odometerKm;
	}
}
