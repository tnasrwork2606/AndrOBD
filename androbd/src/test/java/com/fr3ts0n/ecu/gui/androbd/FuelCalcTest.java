package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Fuel from mass air flow, and the deceleration fuel cut rule.
 */
public class FuelCalcTest
{
	private static final double TOLERANCE = 0.0001;

	@Test
	public void litresPerHourFromMaf()
	{
		// 5.5 g/s is the idle-ish value from the imported fault record
		double expected = 5.5 * 3600.0 / (14.7 * 745.0);
		assertEquals(expected, FuelCalc.litresPerHour(5.5), TOLERANCE);
	}

	@Test
	public void noFlowMeansNoFuel()
	{
		assertEquals(0.0, FuelCalc.litresPerHour(0.0), TOLERANCE);
		assertEquals(0.0, FuelCalc.litresPerHour(-3.0), TOLERANCE);
	}

	@Test
	public void litresPer100KmNeedsMovement()
	{
		assertTrue(Double.isNaN(FuelCalc.litresPer100Km(2.0, 0.0)));
		assertEquals(10.0, FuelCalc.litresPer100Km(6.4, 64.0), 0.01);
	}

	@Test
	public void fuelCutOnlyWhenDataShowsIt()
	{
		assertTrue(FuelCalc.isFuelCut(64.0, 1.0, 1751.0));
		assertFalse(FuelCalc.isFuelCut(64.0, 24.7, 1751.0));
		assertFalse(FuelCalc.isFuelCut(4.0, 0.5, 1751.0));
		assertFalse(FuelCalc.isFuelCut(64.0, 0.5, 800.0));
	}

	@Test
	public void integrationUsesTheTrapezoid()
	{
		// 10 L/h for one hour is 10 litres
		assertEquals(10.0, FuelCalc.integratePerHour(10.0, 10.0, 3600000.0), TOLERANCE);
		// 0 to 10 L/h over one hour is 5 litres
		assertEquals(5.0, FuelCalc.integratePerHour(0.0, 10.0, 3600000.0), TOLERANCE);
		// no time, no fuel
		assertEquals(0.0, FuelCalc.integratePerHour(5.0, 5.0, 0.0), TOLERANCE);
	}

	@Test
	public void averageConsumption()
	{
		assertEquals(8.0, FuelCalc.averageLitresPer100Km(4.0, 50.0), TOLERANCE);
		assertTrue(Double.isNaN(FuelCalc.averageLitresPer100Km(4.0, 0.0)));
	}

	@Test
	public void distanceFromSpeedOverOneHour()
	{
		// 100 km/h held for one hour is 100 km
		assertEquals(100.0, FuelCalc.integratePerHour(100.0, 100.0, 3600000.0), TOLERANCE);
	}
}
