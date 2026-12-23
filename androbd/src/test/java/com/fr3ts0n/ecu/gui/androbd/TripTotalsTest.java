package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * A total is only reported when the reading behind it really arrived.
 */
public class TripTotalsTest
{
	@Test
	public void aFreshTripHasNoMeasuredTotals()
	{
		TripTotals totals = new TripTotals();
		assertFalse(totals.hasDistance());
		assertFalse(totals.hasSpeed());
		assertFalse(totals.hasFuel());
		assertFalse(totals.hasRpm());
		assertFalse(totals.hasCoolant());
	}

	@Test
	public void anRpmReadingMakesOnlyRpmMeasured()
	{
		TripTotals totals = new TripTotals();
		totals.add(1000L, TripStore.PID_RPM, 800.0);
		assertTrue(totals.hasRpm());
		assertFalse("no speed, so no distance", totals.hasDistance());
		assertFalse("no air flow, so no fuel", totals.hasFuel());
		assertFalse(totals.hasCoolant());
	}

	@Test
	public void speedAndAirFlowMakeDistanceAndFuelMeasured()
	{
		TripTotals totals = new TripTotals();
		totals.add(1000L, TripStore.PID_SPEED, 64.0);
		totals.add(1000L, TripStore.PID_MAF, 5.5);
		assertTrue(totals.hasDistance());
		assertTrue(totals.hasFuel());
		assertFalse(totals.hasRpm());
	}

	@Test
	public void aNewTripStartsWithoutMeasuredTotals()
	{
		TripTotals totals = new TripTotals();
		totals.add(1000L, TripStore.PID_COOLANT, 88.0);
		totals.add(1000L, TripStore.PID_SPEED, 30.0);
		totals.reset();
		assertFalse(totals.hasCoolant());
		assertFalse(totals.hasDistance());
	}
}
