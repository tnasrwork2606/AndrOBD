/*
 * Yaris Monitor - which readings are saved, his point 9
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * His point 9: a K-line car saves every reading; a CAN car saves each PID at most
 * twice a second; around a mark or a fault everything is kept; and 11 and 47 stay
 * together.
 */
public class SaveThrottleTest
{
	private static final long START = 1_700_000_000_000L;

	@Test
	public void aKlineCarSavesEveryReading()
	{
		SaveThrottle throttle = new SaveThrottle();
		int saved = 0;
		// forty answers a second for one second
		for (int i = 0; i < 40; i++)
		{
			if (throttle.shouldSave(false, 0x0C, START + i * 25L))
			{
				saved++;
			}
		}
		assertEquals("every K-line reading is saved, as b13 did", 40, saved);
	}

	@Test
	public void aCanCarSavesAtMostTwiceASecond()
	{
		SaveThrottle throttle = new SaveThrottle();
		int saved = 0;
		for (int i = 0; i < 40; i++)
		{
			if (throttle.shouldSave(true, 0x0C, START + i * 25L))
			{
				saved++;
			}
		}
		assertTrue("at most twice a second, and at least once: " + saved,
			saved >= 2 && saved <= 3);
	}

	@Test
	public void everyReadingAroundAMarkIsKept()
	{
		SaveThrottle throttle = new SaveThrottle();
		throttle.openWindow(START);
		int saved = 0;
		// forty answers a second, one second before the mark
		for (int i = 0; i < 40; i++)
		{
			if (throttle.shouldSave(true, 0x0C, START - 1000L + i * 25L))
			{
				saved++;
			}
		}
		assertEquals("inside the window every reading is kept", 40, saved);
	}

	@Test
	public void theWindowEndsSixtySecondsAfterTheMoment()
	{
		SaveThrottle throttle = new SaveThrottle();
		throttle.openWindow(START);
		assertTrue(throttle.inWindow(START + 59_000L));
		assertFalse(throttle.inWindow(START + 61_000L));
		assertTrue(throttle.inWindow(START - 59_000L));
		assertFalse(throttle.inWindow(START - 61_000L));
	}

	@Test
	public void overlappingWindowsAreOne()
	{
		SaveThrottle throttle = new SaveThrottle();
		throttle.openWindow(START);
		throttle.openWindow(START + 30_000L);
		assertTrue("the merged window reaches the second mark plus a minute",
			throttle.inWindow(START + 89_000L));
		assertFalse(throttle.inWindow(START + 91_000L));
	}

	@Test
	public void onlyTheFirstFaultOfATripOpensAWindow()
	{
		SaveThrottle throttle = new SaveThrottle();
		assertTrue("the first fault opens the window", throttle.openFaultWindow(START));
		assertTrue(throttle.inWindow(START + 1000L));
		assertFalse("a fault which stays set does not open another",
			throttle.openFaultWindow(START + 300_000L));
		assertFalse("so the trip is not kept in full",
			throttle.inWindow(START + 300_000L));
	}

	@Test
	public void aMarkAlwaysOpensItsWindow()
	{
		SaveThrottle throttle = new SaveThrottle();
		throttle.openWindow(START);
		throttle.openWindow(START + 300_000L);
		assertTrue("a second mark opens its own window", throttle.inWindow(START + 301_000L));
	}

	@Test
	public void theThrottlePairIsSavedTogether()
	{
		SaveThrottle throttle = new SaveThrottle();
		assertTrue(throttle.shouldSave(true, SaveThrottle.PID_THROTTLE, START));
		// the pair is saved at the same moment without waiting for its own gap
		assertTrue(throttle.shouldSave(true, SaveThrottle.PID_THROTTLE_2, START));
		// and a second reading of one of them right after is held back as usual
		assertFalse(throttle.shouldSave(true, SaveThrottle.PID_THROTTLE_2, START + 100L));
	}
}
