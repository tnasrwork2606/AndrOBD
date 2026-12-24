package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * A needle may ease between two real readings, for no longer than 300 ms, and
 * never past the newer reading.
 */
public class NeedleEaseTest
{
	private static final float TOLERANCE = 0.001f;

	@Test
	public void theMoveStartsAtTheOldReading()
	{
		assertEquals(10f, NeedleEase.angle(10f, 50f, 0L), TOLERANCE);
	}

	@Test
	public void theMoveEndsAtTheNewReading()
	{
		assertEquals(50f, NeedleEase.angle(10f, 50f, 300L), TOLERANCE);
	}

	@Test
	public void halfWayThroughTheMoveIsHalfWayBetween()
	{
		assertEquals(30f, NeedleEase.angle(10f, 50f, 150L), TOLERANCE);
	}

	@Test
	public void theMoveNeverLastsLongerThanThreeHundredMilliseconds()
	{
		assertEquals(300L, NeedleEase.MAX_DURATION_MS);
		assertEquals(50f, NeedleEase.angle(10f, 50f, 5000L), TOLERANCE);
	}

	@Test
	public void aMoveIsRunningUntilItEnds()
	{
		assertTrue(NeedleEase.isRunning(299L));
		assertFalse(NeedleEase.isRunning(300L));
	}

	@Test
	public void theNeedleNeverGoesPastTheReading()
	{
		for (long elapsed = 0L; elapsed <= 400L; elapsed += 10L)
		{
			float angle = NeedleEase.angle(0f, 90f, elapsed);
			assertTrue("angle " + angle + " at " + elapsed + " ms", angle >= 0f && angle <= 90f);
		}
	}
}
