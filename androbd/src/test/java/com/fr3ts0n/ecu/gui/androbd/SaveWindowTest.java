/*
 * Yaris Monitor - the readings kept around a mark or a fault
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * His last item: on a fast link the readings are held in memory and written around
 * a mark or a fault only - one minute before and one minute after - at most 6000
 * held, nothing written twice, in time order, overlapping windows merged.
 */
public class SaveWindowTest
{
	private static final long S = 1000000L;

	@Test
	public void aReadingWithNoMomentIsOnlyHeld()
	{
		SaveWindow window = new SaveWindow();
		assertFalse("nothing writes it", window.offer(S));
		assertFalse(window.offer(S + 250L));
		assertEquals("held, not written", 2, window.heldCount());
		assertEquals("no window yet", 0, window.windowCount());
	}

	@Test
	public void aMarkWritesTheMinuteBeforeIt()
	{
		SaveWindow window = new SaveWindow();
		for (long t = S - 120000L; t < S; t += 1000L)
		{
			window.offer(t);
		}
		long[] written = window.moment(S);
		// the sixty readings of the minute before the moment, in time order
		assertEquals(60, written.length);
		assertEquals("the first of the window", S - 60000L, written[0]);
		assertEquals("the last one held", S - 1000L, written[written.length - 1]);
		assertEquals("the older minute is still held", 60, window.heldCount());
	}

	@Test
	public void aReadingAfterTheMomentIsWrittenAndTheOlderOneIsNotWrittenTwice()
	{
		SaveWindow window = new SaveWindow();
		window.offer(S - 1000L);
		long[] written = window.moment(S);
		assertArrayEquals(new long[]{S - 1000L}, written);
		assertTrue("inside the window after the moment", window.offer(S + 1000L));
		assertFalse("past the window", window.offer(S + 61000L));
		// the reading past the window is held, not written, and the one written
		// before the moment is not held any more: nothing can write it twice
		assertEquals(1, window.heldCount());
	}

	@Test
	public void twoMarksWhichOverlapAreOneWindow()
	{
		SaveWindow window = new SaveWindow();
		for (long t = S - 30000L; t < S; t += 1000L)
		{
			window.offer(t);
		}
		assertEquals("the first window", 30, window.moment(S).length);
		for (long t = S + 1000L; t <= S + 30000L; t += 1000L)
		{
			window.offer(t);
		}
		// the second mark is inside the first window: nothing is written twice
		assertEquals("the merged window", 0, window.moment(S + 20000L).length);
		assertEquals("and one window is open", 1, window.windowCount());
	}

	@Test
	public void theHeldReadingsAreCapped()
	{
		SaveWindow window = new SaveWindow();
		for (int i = 0; i < SaveWindow.MAX_HELD + 500; i++)
		{
			window.offer(S + i * 25L);
		}
		assertEquals("no more than the cap", SaveWindow.MAX_HELD, window.heldCount());
		// the oldest are dropped, so a moment far later writes the newest ones
		long moment = S + (SaveWindow.MAX_HELD + 500) * 25L;
		long[] written = window.moment(moment);
		assertEquals("a whole minute at forty a second", 2400, written.length);
		assertEquals("and in time order", written[written.length - 1],
			written[0] + (written.length - 1) * 25L);
	}
}
