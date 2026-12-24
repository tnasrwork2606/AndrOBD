package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * A reading counts as live for three seconds. After that the page has to show
 * "--", never an old number as if it were live.
 */
public class LiveValuesTest
{
	private static final long NOW = 1000000L;

	@Before
	public void clearTheReadings()
	{
		LiveValues.clear();
	}

	@Test
	public void aFreshReadingIsShown()
	{
		LiveValues.put(TripStore.PID_RPM, 2200.0, NOW);
		assertEquals(2200.0, LiveValues.value(TripStore.PID_RPM, NOW + 100L), 0.001);
	}

	@Test
	public void aReadingJustInsideThreeSecondsIsStillLive()
	{
		LiveValues.put(TripStore.PID_SPEED, 83.0, NOW);
		assertEquals(83.0, LiveValues.value(TripStore.PID_SPEED, NOW + 2999L), 0.001);
	}

	@Test
	public void aReadingOlderThanThreeSecondsIsNotLive()
	{
		LiveValues.put(TripStore.PID_SPEED, 83.0, NOW);
		assertTrue(Double.isNaN(LiveValues.value(TripStore.PID_SPEED, NOW + 3001L)));
	}

	@Test
	public void aPidThatNeverArrivedIsMissing()
	{
		assertTrue(Double.isNaN(LiveValues.value(TripStore.PID_COOLANT, NOW)));
		assertEquals(CockpitText.MISSING, CockpitText.number(
			LiveValues.value(TripStore.PID_COOLANT, NOW), 0));
	}

	@Test
	public void aStaleReadingBecomesTheMissingMark()
	{
		LiveValues.put(TripStore.PID_COOLANT, 85.0, NOW);
		assertEquals("85", CockpitText.number(LiveValues.value(TripStore.PID_COOLANT, NOW + 500L), 0));
		assertEquals(CockpitText.MISSING,
			CockpitText.number(LiveValues.value(TripStore.PID_COOLANT, NOW + 3001L), 0));
	}

	@Test
	public void aNewReadingReplacesTheOldOne()
	{
		LiveValues.put(TripStore.PID_SPEED, 40.0, NOW);
		LiveValues.put(TripStore.PID_SPEED, 60.0, NOW + 200L);
		assertEquals(60.0, LiveValues.value(TripStore.PID_SPEED, NOW + 300L), 0.001);
	}

	@Test
	public void theArrivalTimeIsKept()
	{
		LiveValues.put(TripStore.PID_MAF, 9.5, NOW);
		assertEquals(NOW, LiveValues.timestamp(TripStore.PID_MAF, NOW));
		assertEquals(-1L, LiveValues.timestamp(TripStore.PID_RPM, NOW));
	}

	@Test
	public void aNewConnectionForgetsEverything()
	{
		LiveValues.put(TripStore.PID_SPEED, 83.0, NOW);
		LiveValues.clear();
		assertTrue(Double.isNaN(LiveValues.value(TripStore.PID_SPEED, NOW + 1L)));
	}

	@Test
	public void theThreeSecondLimitIsWhatThePagesUse()
	{
		assertEquals(3000L, LiveValues.MAX_AGE_MS);
	}
}
