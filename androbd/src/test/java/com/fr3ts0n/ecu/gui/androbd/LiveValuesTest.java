package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * A reading counts as live for three seconds if it is a fast one, and for two
 * and a half request periods if it is slower. After that the page has to show
 * "--", never an old number as if it were live. A clock that goes back is not
 * evidence of a fresh reading.
 */
public class LiveValuesTest
{
	private static final long NOW = 1000000L;

	@Before
	public void clearTheReadings()
	{
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
		PollPlanner.setKeepPeriodMs(PollPlanner.KEEP_MS);
		LiveValues.clear();
	}

	@After
	public void tidyUp()
	{
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
		PollPlanner.setKeepPeriodMs(PollPlanner.KEEP_MS);
		LiveValues.clear();
	}

	@Test
	public void aFreshReadingIsShown()
	{
		LiveValues.put(TripStore.PID_RPM, 2200.0, NOW);
		assertEquals(2200.0, LiveValues.value(TripStore.PID_RPM, NOW + 100L), 0.001);
	}

	@Test
	public void aFastReadingIsLiveForThreeSeconds()
	{
		LiveValues.put(TripStore.PID_SPEED, 83.0, NOW);
		assertEquals(83.0, LiveValues.value(TripStore.PID_SPEED, NOW + 2999L), 0.001);
		assertTrue(Double.isNaN(LiveValues.value(TripStore.PID_SPEED, NOW + 3001L)));
		assertEquals(LiveValues.FAST_MAX_AGE_MS, LiveValues.limitFor(TripStore.PID_SPEED));
	}

	@Test
	public void everyFastReadingUsesTheSameLimit()
	{
		/* His K5 review, item 11: no car is known at the start any more, and PID 47 is
		   a fast reading on the Yaris only, so this test says which car it means. */
		long was = LiveValues.getCarId();
		LiveValues.setCarId(CarProfile.YARIS);
		try
		{
			for (int pid : new int[]{0x0C, 0x0D, 0x10, 0x11, 0x47})
		{
				assertTrue("pid " + pid, LiveValues.isFast(pid));
				assertEquals(LiveValues.FAST_MAX_AGE_MS, LiveValues.limitFor(pid));
			}
		}
		finally
		{
			LiveValues.setCarId(was);
		}
	}

	@Test
	public void aSlowReadingGetsTwoAndAHalfOfItsOwnPeriods()
	{
		// five seconds in the normal mode
		assertEquals(12500L, LiveValues.limitFor(TripStore.PID_COOLANT));
		// thirty seconds in slow mode: the other slow readings follow it
		PollPlanner.setGroupPeriods(0L, 5000L, 30000L);
		assertEquals(75000L, LiveValues.limitFor(0x06));
		// but the three the cockpit shows are kept at ten seconds
		assertEquals(25000L, LiveValues.limitFor(TripStore.PID_COOLANT));
		assertEquals(25000L, LiveValues.limitFor(0x04));
		assertEquals(25000L, LiveValues.limitFor(0x42));
	}

	@Test
	public void aSlowReadingStaysLiveBetweenTwoRequests()
	{
		// a coolant reading every five seconds must not blink to "--"
		LiveValues.put(TripStore.PID_COOLANT, 85.0, NOW);
		assertEquals(85.0, LiveValues.value(TripStore.PID_COOLANT, NOW + 4900L), 0.001);
		assertEquals(85.0, LiveValues.value(TripStore.PID_COOLANT, NOW + 6000L), 0.001);
		assertTrue(Double.isNaN(LiveValues.value(TripStore.PID_COOLANT, NOW + 12600L)));
	}

	@Test
	public void aClockThatGoesBackDoesNotMakeAnOldReadingLive()
	{
		LiveValues.put(TripStore.PID_SPEED, 83.0, NOW);
		// the elapsed clock cannot do this, but a wall clock could
		assertTrue(Double.isNaN(LiveValues.value(TripStore.PID_SPEED, NOW - 5000L)));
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
		assertEquals("85", CockpitText.number(
			LiveValues.value(TripStore.PID_COOLANT, NOW + 500L), 0));
		assertEquals(CockpitText.MISSING, CockpitText.number(
			LiveValues.value(TripStore.PID_COOLANT, NOW + 13000L), 0));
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
	public void theThreeSecondLimitIsWhatFastReadingsUse()
	{
		assertEquals(3000L, LiveValues.FAST_MAX_AGE_MS);
		assertEquals(2.5, LiveValues.AGE_IN_PERIODS, 0.001);
	}
}
