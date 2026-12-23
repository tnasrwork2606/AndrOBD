package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The factor suggested between two full tanks.
 */
public class FuelCalibrationTest
{
	@Test
	public void factorIsActualOverEstimated()
	{
		assertEquals(1.1, FuelCalibration.suggestFactor(44.0, 40.0), 0.0001);
		assertEquals(0.9, FuelCalibration.suggestFactor(36.0, 40.0), 0.0001);
	}

	@Test
	public void noFactorWithoutBothNumbers()
	{
		assertTrue(Double.isNaN(FuelCalibration.suggestFactor(0.0, 40.0)));
		assertTrue(Double.isNaN(FuelCalibration.suggestFactor(40.0, 0.0)));
	}

	@Test
	public void absurdDifferenceGivesNoFactor()
	{
		assertTrue(Double.isNaN(FuelCalibration.suggestFactor(200.0, 10.0)));
		assertTrue(Double.isNaN(FuelCalibration.suggestFactor(1.0, 100.0)));
	}

	@Test
	public void smallDifferenceIsNegligible()
	{
		assertTrue(FuelCalibration.isNegligible(1.01));
		assertFalse(FuelCalibration.isNegligible(1.1));
		assertTrue(FuelCalibration.isNegligible(Double.NaN));
	}

	@Test
	public void missingTripsAreFlagged()
	{
		assertTrue(FuelCalibration.tripsMayBeMissing(0.0, 0.0, 0));
		assertTrue(FuelCalibration.tripsMayBeMissing(5.0, 0.0, 3));
		assertFalse(FuelCalibration.tripsMayBeMissing(5.0, 80.0, 3));
	}

	@Test
	public void applyingTheFactorKeepsTheEstimateWhenThereIsNone()
	{
		assertEquals(40.0, FuelCalibration.applyFactor(40.0, Double.NaN), 0.0001);
		assertEquals(44.0, FuelCalibration.applyFactor(40.0, 1.1), 0.0001);
	}
}
