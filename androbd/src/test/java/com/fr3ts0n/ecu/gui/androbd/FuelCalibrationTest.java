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
		assertTrue(FuelCalibration.tripsMayBeMissing(0.0, 0.0, 0, Double.NaN));
		assertTrue(FuelCalibration.tripsMayBeMissing(5.0, 0.0, 3, Double.NaN));
		assertFalse(FuelCalibration.tripsMayBeMissing(5.0, 80.0, 3, Double.NaN));
	}

	@Test
	public void theOdometerRevealsMissingTrips()
	{
		// 100 km on the odometer, only 80 km recorded
		assertTrue(FuelCalibration.tripsMayBeMissing(5.0, 80.0, 3, 100.0));
		// 100 km on the odometer, 98 km recorded
		assertFalse(FuelCalibration.tripsMayBeMissing(5.0, 98.0, 3, 100.0));
	}

	@Test
	public void partialFillsBetweenTwoFullTanksCount()
	{
		java.util.List<FuelFill> fills = new java.util.ArrayList<FuelFill>();
		fills.add(new FuelFill(1000L, 40.0, true, Double.NaN));
		fills.add(new FuelFill(2000L, 10.0, false, Double.NaN));
		fills.add(new FuelFill(3000L, 12.5, false, Double.NaN));
		fills.add(new FuelFill(4000L, 35.0, true, Double.NaN));
		assertEquals(57.5, FuelCalibration.actualLitresBetween(fills, 1000L, 4000L), 0.0001);
	}

	@Test
	public void theOdometerDifferenceIsTakenWhenBothTanksHaveIt()
	{
		java.util.List<FuelFill> fills = new java.util.ArrayList<FuelFill>();
		fills.add(new FuelFill(1000L, 40.0, true, 50000.0));
		fills.add(new FuelFill(2000L, 10.0, false, 50120.0));
		fills.add(new FuelFill(4000L, 35.0, true, 50500.0));
		assertEquals(500.0, FuelCalibration.odometerDelta(fills, 1000L, 4000L), 0.0001);
	}

	/**
	 * The way the app reads it: the fills between the last two full tanks,
	 * selected by the same rule the database query uses, then the odometer
	 * difference and the litres. The earlier full tank is in the list for its
	 * odometer only.
	 */
	@Test
	public void theAppSelectionWarnsWhenTripsAreMissing()
	{
		java.util.List<FuelFill> all = new java.util.ArrayList<FuelFill>();
		all.add(new FuelFill(500L, 30.0, true, 49400.0));   // older tank, outside
		all.add(new FuelFill(1000L, 40.0, true, 50000.0));  // earlier full tank
		all.add(new FuelFill(2000L, 10.0, false, Double.NaN));
		all.add(new FuelFill(4000L, 35.0, true, 50500.0));  // later full tank
		all.add(new FuelFill(5000L, 20.0, false, Double.NaN)); // after the later tank

		java.util.List<FuelFill> selected = FuelCalibration.selectBetween(all, 1000L, 4000L);
		assertEquals(3, selected.size());
		assertEquals(500.0, FuelCalibration.odometerDelta(selected, 1000L, 4000L), 0.0001);
		// the litres of the earlier tank belong to the distance before it
		assertEquals(45.0, FuelCalibration.actualLitresBetween(selected, 1000L, 4000L), 0.0001);
		// 100 km recorded against 500 km on the odometer
		assertTrue(FuelCalibration.tripsMayBeMissing(45.0, 100.0, 3,
			FuelCalibration.odometerDelta(selected, 1000L, 4000L)));
	}

	@Test
	public void withoutOdometerReadingsThereIsNoDifference()
	{
		java.util.List<FuelFill> fills = new java.util.ArrayList<FuelFill>();
		fills.add(new FuelFill(1000L, 40.0, true, Double.NaN));
		fills.add(new FuelFill(4000L, 35.0, true, Double.NaN));
		assertTrue(Double.isNaN(FuelCalibration.odometerDelta(fills, 1000L, 4000L)));
	}

	@Test
	public void applyingTheFactorKeepsTheEstimateWhenThereIsNone()
	{
		assertEquals(40.0, FuelCalibration.applyFactor(40.0, Double.NaN), 0.0001);
		assertEquals(44.0, FuelCalibration.applyFactor(40.0, 1.1), 0.0001);
	}
}
