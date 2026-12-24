package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The consumption shown while driving is the current burn, smoothed over three
 * seconds: litres per hour over the speed, litres per hour under five
 * kilometres an hour, zero during a fuel cut, and "--" when the air flow or the
 * speed is missing.
 */
public class FuelDisplayTest
{
	private static final long START = 500000L;

	private FuelDisplay.Meter meter()
	{
		return new FuelDisplay.Meter();
	}

	/** feed a steady burn and speed for three seconds */
	private void feed(FuelDisplay.Meter meter, long from, double litresPerHour, double speedKmh)
	{
		for (long t = from; t <= from + FuelDisplay.WINDOW_MS; t += 500L)
		{
			meter.add(t, litresPerHour, speedKmh);
		}
	}

	@Test
	public void aMovingCarShowsLitresPerHundredKilometres()
	{
		FuelDisplay.Meter meter = meter();
		feed(meter, START, 9.0, 60.0);
		FuelDisplay.Reading reading = meter.current(START + FuelDisplay.WINDOW_MS, false);
		// 9 litres an hour at 60 km/h is 15 litres per hundred
		assertEquals(15.0, reading.value, 0.01);
		assertEquals(FuelDisplay.UNIT_PER_100KM, reading.unit);
		assertFalse(reading.perHour);
	}

	@Test
	public void theNumberFollowsTheCurrentBurnAndNotTheTripAverage()
	{
		FuelDisplay.Meter meter = meter();
		feed(meter, START, 3.0, 60.0);
		assertEquals(5.0, meter.current(START + FuelDisplay.WINDOW_MS, false).value, 0.01);
		feed(meter, START + 4000L, 12.0, 60.0);
		assertEquals(20.0, meter.current(START + 8000L, false).value, 0.01);
	}

	@Test
	public void aStandingCarShowsLitresPerHour()
	{
		FuelDisplay.Meter meter = meter();
		feed(meter, START, 0.9, 0.0);
		FuelDisplay.Reading reading = meter.current(START + FuelDisplay.WINDOW_MS, false);
		assertEquals(0.9, reading.value, 0.01);
		assertEquals(FuelDisplay.UNIT_PER_HOUR, reading.unit);
		assertTrue(reading.perHour);
	}

	@Test
	public void theSwitchIsAtFiveKilometresAnHour()
	{
		FuelDisplay.Meter meter = meter();
		feed(meter, START, 1.2, 4.9);
		assertTrue(meter.current(START + FuelDisplay.WINDOW_MS, false).perHour);
		FuelDisplay.Meter faster = meter();
		feed(faster, START, 1.2, 5.0);
		assertFalse(faster.current(START + FuelDisplay.WINDOW_MS, false).perHour);
	}

	@Test
	public void aFuelCutShowsZero()
	{
		FuelDisplay.Meter meter = meter();
		feed(meter, START, 9.0, 60.0);
		FuelDisplay.Reading reading = meter.current(START + FuelDisplay.WINDOW_MS, true);
		assertEquals(0.0, reading.value, 0.0001);
		assertEquals(FuelDisplay.UNIT_PER_100KM, reading.unit);
	}

	@Test
	public void aFuelCutWhileStandingShowsZeroPerHour()
	{
		FuelDisplay.Meter meter = meter();
		feed(meter, START, 0.9, 0.0);
		FuelDisplay.Reading reading = meter.current(START + FuelDisplay.WINDOW_MS, true);
		assertEquals(0.0, reading.value, 0.0001);
		assertEquals(FuelDisplay.UNIT_PER_HOUR, reading.unit);
	}

	@Test
	public void aFuelCutWithNothingFreshIsMissing()
	{
		FuelDisplay.Meter meter = meter();
		// a connection that dropped during a cut must not keep showing 0.0
		assertTrue(Double.isNaN(meter.current(START, true).value));
		feed(meter, START, 9.0, 60.0);
		assertTrue(Double.isNaN(meter.current(START + 10000L, true).value));
	}

	@Test
	public void withNoReadingAtAllTheValueIsMissing()
	{
		FuelDisplay.Meter meter = meter();
		assertTrue(Double.isNaN(meter.current(START, false).value));
	}

	@Test
	public void aReadingOlderThanTheWindowIsMissing()
	{
		FuelDisplay.Meter meter = meter();
		feed(meter, START, 9.0, 60.0);
		assertTrue(Double.isNaN(meter.current(START + 10000L, false).value));
	}

	@Test
	public void aMissingAirFlowOrSpeedIsNotZero()
	{
		FuelDisplay.Meter meter = meter();
		meter.add(START, Double.NaN, 60.0);
		meter.add(START, 9.0, Double.NaN);
		assertEquals(0, meter.size());
		assertTrue(Double.isNaN(meter.current(START, false).value));
	}

	@Test
	public void theAirFlowStoppingEndsTheNumberAfterThreeSeconds()
	{
		FuelDisplay.Meter meter = meter();
		feed(meter, START, 9.0, 60.0);
		long last = START + FuelDisplay.WINDOW_MS;
		assertFalse(Double.isNaN(meter.current(last + 1000L, false).value));
		assertTrue(Double.isNaN(meter.current(last + 3100L, false).value));
	}

	@Test
	public void aNewTripStartsTheSmoothingAgain()
	{
		FuelDisplay.Meter meter = meter();
		feed(meter, START, 9.0, 60.0);
		meter.reset();
		assertEquals(0, meter.size());
		assertTrue(Double.isNaN(meter.current(START + 100L, false).value));
	}

	@Test
	public void theWindowIsAboutThreeSeconds()
	{
		assertEquals(3000L, FuelDisplay.WINDOW_MS);
		assertEquals(5.0, FuelDisplay.STATIONARY_KMH, 0.001);
	}
}
