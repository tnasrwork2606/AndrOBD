package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * A standing car burns litres per hour, a moving one litres per 100 km, and a
 * fuel cut shows zero.
 */
public class FuelDisplayTest
{
	@Test
	public void aMovingCarShowsLitresPerHundredKilometres()
	{
		FuelDisplay.Reading reading = FuelDisplay.consumption(8.3, 1.2, 60.0, false);
		assertEquals(8.3, reading.value, 0.001);
		assertEquals(FuelDisplay.UNIT_PER_100KM, reading.unit);
		assertFalse(reading.perHour);
	}

	@Test
	public void aCarJustUnderFiveShowsLitresPerHour()
	{
		FuelDisplay.Reading reading = FuelDisplay.consumption(8.3, 1.2, 4.9, false);
		assertEquals(1.2, reading.value, 0.001);
		assertEquals(FuelDisplay.UNIT_PER_HOUR, reading.unit);
		assertTrue(reading.perHour);
	}

	@Test
	public void fiveKilometresAnHourIsAlreadyMoving()
	{
		FuelDisplay.Reading reading = FuelDisplay.consumption(8.3, 1.2, 5.0, false);
		assertEquals(8.3, reading.value, 0.001);
		assertEquals(FuelDisplay.UNIT_PER_100KM, reading.unit);
		assertFalse(reading.perHour);
	}

	@Test
	public void aStandingCarShowsLitresPerHour()
	{
		FuelDisplay.Reading reading = FuelDisplay.consumption(8.3, 0.9, 0.0, false);
		assertEquals(0.9, reading.value, 0.001);
		assertEquals(FuelDisplay.UNIT_PER_HOUR, reading.unit);
	}

	@Test
	public void aMissingSpeedIsTreatedAsStanding()
	{
		FuelDisplay.Reading reading = FuelDisplay.consumption(8.3, 0.9, Double.NaN, false);
		assertEquals(0.9, reading.value, 0.001);
		assertEquals(FuelDisplay.UNIT_PER_HOUR, reading.unit);
	}

	@Test
	public void aFuelCutWhileMovingShowsZero()
	{
		FuelDisplay.Reading reading = FuelDisplay.consumption(8.3, 1.2, 60.0, true);
		assertEquals(0.0, reading.value, 0.0001);
		assertEquals(FuelDisplay.UNIT_PER_100KM, reading.unit);
	}

	@Test
	public void aFuelCutWhileStandingShowsZeroPerHour()
	{
		FuelDisplay.Reading reading = FuelDisplay.consumption(8.3, 1.2, 0.0, true);
		assertEquals(0.0, reading.value, 0.0001);
		assertEquals(FuelDisplay.UNIT_PER_HOUR, reading.unit);
	}

	@Test
	public void theSwitchHappensAtFive()
	{
		assertEquals(5.0, FuelDisplay.STATIONARY_KMH, 0.001);
	}
}
