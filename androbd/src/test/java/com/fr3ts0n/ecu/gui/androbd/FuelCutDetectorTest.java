package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The fuel cut rule has to work with the throttle values this car really
 * produces: closed throttle reads about 17 to 18 percent on PID 11, and a
 * steady cruise sits around 24 to 25 percent.
 */
public class FuelCutDetectorTest
{
	/** the closed position is learned at idle: engine running, car standing still */
	private FuelCutDetector learnClosedThrottle(double closedPct)
	{
		FuelCutDetector detector = new FuelCutDetector();
		for (int i = 0; i < FuelCutDetector.LEARN_SAMPLES; i++)
		{
			detector.onThrottle(closedPct, 0.0, 850.0);
		}
		return detector;
	}

	@Test
	public void closedThrottleAtSeventeenPercentIsAFuelCut()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(17.3, 60.0, 2000.0);
		assertEquals(17.3, detector.getClosedThrottlePct(), 0.0001);
		assertTrue(detector.isFuelCut(60.0, 2000.0, 1000L));
	}

	@Test
	public void openThrottleIsNotAFuelCut()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(24.7, 60.0, 2000.0);
		assertFalse(detector.isFuelCut(60.0, 2000.0, 1000L));
	}

	/**
	 * His drive: idle at 17.3 percent, pull away, then hold 24.7 percent at
	 * 64 km/h and 1751 rpm. Not one sample may count as a fuel cut.
	 */
	@Test
	public void aSteadyCruiseIsNeverAFuelCut()
	{
		FuelCutDetector detector = new FuelCutDetector();
		detector.onThrottle(17.3, 0.0, 850.0); // standing at the lights
		int cuts = 0;
		for (int i = 0; i < 60; i++)
		{
			detector.onThrottle(24.7, 64.0, 1751.0);
			if (detector.isFuelCut(64.0, 1751.0, 2000L + i * 100L))
			{
				cuts++;
			}
		}
		assertEquals(0, cuts);
		assertEquals(17.3, detector.getClosedThrottlePct(), 0.0001);
	}

	/** a cruise seen before any idle sample must not become the closed value */
	@Test
	public void aCruiseWithoutAnIdleSampleNeverClaimsACut()
	{
		FuelCutDetector detector = new FuelCutDetector();
		detector.onThrottle(24.7, 64.0, 1751.0);
		assertFalse(detector.hasClosedValue());
		assertFalse(detector.isFuelCut(64.0, 1751.0, 1000L));
	}

	/** the closed position belongs to the car, not to the trip */
	@Test
	public void theLearnedValueSurvivesATripChange()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.resetForTrip();
		assertEquals(17.3, detector.getClosedThrottlePct(), 0.0001);
		detector.onThrottle(17.3, 60.0, 2000.0);
		assertTrue(detector.isFuelCut(60.0, 2000.0, 1000L));
	}

	@Test
	public void theLearnedValueFollowsTheLowestThrottleSeen()
	{
		FuelCutDetector detector = learnClosedThrottle(18.4);
		detector.onThrottle(17.3, 60.0, 2000.0);
		assertEquals(17.3, detector.getClosedThrottlePct(), 0.0001);
		detector.onThrottle(17.3, 60.0, 2000.0);
		assertTrue(detector.isFuelCut(60.0, 2000.0, 1000L));
		detector.onThrottle(18.4, 60.0, 2000.0);
		assertTrue(detector.isFuelCut(60.0, 2000.0, 1000L));
	}

	/** a value learned on an earlier run is taken back instead of learned again */
	@Test
	public void aStoredValueIsTakenBack()
	{
		FuelCutDetector detector = new FuelCutDetector();
		detector.restoreClosed(17.3);
		detector.onThrottle(17.3, 60.0, 2000.0);
		assertTrue(detector.isFuelCut(60.0, 2000.0, 1000L));
	}

	@Test
	public void standingStillIsNotAFuelCut()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(17.3, 0.0, 2000.0);
		assertFalse(detector.isFuelCut(0.0, 2000.0, 1000L));
	}

	@Test
	public void engineOffIsNotAFuelCut()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(17.3, 60.0, 2000.0);
		assertFalse(detector.isFuelCut(60.0, 800.0, 1000L));
	}

	@Test
	public void nothingIsLearnedYetSoNothingIsClaimed()
	{
		FuelCutDetector detector = new FuelCutDetector();
		detector.onThrottle(17.3, 60.0, 2000.0);
		assertFalse(detector.isFuelCut(60.0, 2000.0, 1000L));
	}

	@Test
	public void aFreshRelativeThrottleCanVetoTheCut()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(17.3, 60.0, 2000.0);
		detector.onRelativeThrottle(7.5, 1000L);
		assertFalse(detector.isFuelCut(60.0, 2000.0, 1000L));
		// a stale relative throttle is ignored, it is polled slowly
		assertTrue(detector.isFuelCut(60.0, 2000.0, 1000L + FuelCutDetector.RELATIVE_FRESH_MS + 1L));
	}

	@Test
	public void resetForgetsTheLearnedValue()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(17.3, 60.0, 2000.0);
		detector.reset();
		assertTrue(Double.isNaN(detector.getClosedThrottlePct()));
		assertFalse(detector.isFuelCut(60.0, 2000.0, 1000L));
	}
}
