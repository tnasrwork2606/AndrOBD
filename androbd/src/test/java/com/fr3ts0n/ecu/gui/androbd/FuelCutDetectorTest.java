package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The fuel cut rule has to work with the throttle values this car really
 * produces: closed throttle reads about 17 to 18 percent on PID 11.
 */
public class FuelCutDetectorTest
{
	private FuelCutDetector learnClosedThrottle(double closedPct)
	{
		FuelCutDetector detector = new FuelCutDetector();
		for (int i = 0; i < FuelCutDetector.LEARN_SAMPLES; i++)
		{
			detector.onThrottle(closedPct, 60.0);
		}
		return detector;
	}

	@Test
	public void closedThrottleAtSeventeenPercentIsAFuelCut()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(17.3, 60.0);
		assertEquals(17.3, detector.getClosedThrottlePct(), 0.0001);
		assertTrue(detector.isFuelCut(60.0, 2000.0, 1000L));
	}

	@Test
	public void openThrottleIsNotAFuelCut()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(24.7, 60.0);
		assertFalse(detector.isFuelCut(60.0, 2000.0, 1000L));
	}

	@Test
	public void theLearnedValueFollowsTheLowestThrottleSeen()
	{
		FuelCutDetector detector = learnClosedThrottle(18.4);
		detector.onThrottle(17.3, 60.0);
		assertEquals(17.3, detector.getClosedThrottlePct(), 0.0001);
		detector.onThrottle(17.3, 60.0);
		assertTrue(detector.isFuelCut(60.0, 2000.0, 1000L));
		detector.onThrottle(18.4, 60.0);
		assertTrue(detector.isFuelCut(60.0, 2000.0, 1000L));
	}

	@Test
	public void standingStillIsNotAFuelCut()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(17.3, 0.0);
		assertFalse(detector.isFuelCut(0.0, 2000.0, 1000L));
	}

	@Test
	public void engineOffIsNotAFuelCut()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(17.3, 60.0);
		assertFalse(detector.isFuelCut(60.0, 800.0, 1000L));
	}

	@Test
	public void nothingIsLearnedYetSoNothingIsClaimed()
	{
		FuelCutDetector detector = new FuelCutDetector();
		detector.onThrottle(17.3, 60.0);
		assertFalse(detector.isFuelCut(60.0, 2000.0, 1000L));
	}

	@Test
	public void aFreshRelativeThrottleCanVetoTheCut()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(17.3, 60.0);
		detector.onRelativeThrottle(7.5, 1000L);
		assertFalse(detector.isFuelCut(60.0, 2000.0, 1000L));
		// a stale relative throttle is ignored, it is polled slowly
		assertTrue(detector.isFuelCut(60.0, 2000.0, 1000L + FuelCutDetector.RELATIVE_FRESH_MS + 1L));
	}

	@Test
	public void resetForgetsTheLearnedValue()
	{
		FuelCutDetector detector = learnClosedThrottle(17.3);
		detector.onThrottle(17.3, 60.0);
		detector.reset();
		assertTrue(Double.isNaN(detector.getClosedThrottlePct()));
		assertFalse(detector.isFuelCut(60.0, 2000.0, 1000L));
	}
}
