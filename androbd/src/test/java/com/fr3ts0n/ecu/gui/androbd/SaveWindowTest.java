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
 * <p>
 * His review of 1383992a, point 3a: the window holds the readings themselves now, not
 * only their moments, and only the last minute of them, because that is all a mark
 * which comes later can write.
 */
public class SaveWindowTest
{
	private static final long S = 1000000L;

	/** a reading on the bench: it only has to say when it happened */
	private static final class One implements SaveWindow.Kept
	{
		final long ts;

		One(long ts)
		{
			this.ts = ts;
		}

		@Override
		public long momentMs()
		{
			return ts;
		}
	}

	private static long[] moments(SaveWindow.Kept[] items)
	{
		long[] out = new long[items.length];
		for (int i = 0; i < out.length; i++)
		{
			out[i] = items[i].momentMs();
		}
		return out;
	}

	@Test
	public void aReadingWithNoMomentIsOnlyHeld()
	{
		SaveWindow window = new SaveWindow();
		assertFalse("nothing writes it", window.offer(new One(S)));
		assertFalse(window.offer(new One(S + 250L)));
		assertEquals("held, not written", 2, window.heldCount());
		assertEquals("no window yet", 0, window.windowCount());
	}

	@Test
	public void aMarkWritesTheMinuteBeforeIt()
	{
		SaveWindow window = new SaveWindow();
		for (long t = S - 120000L; t < S; t += 1000L)
		{
			window.offer(new One(t));
		}
		long[] written = moments(window.moment(S));
		// the sixty readings of the minute before the moment, in time order
		assertEquals(60, written.length);
		assertEquals("the first of the window", S - 60000L, written[0]);
		assertEquals("the last one held", S - 1000L, written[written.length - 1]);
		// his point 3a: only one minute is held, so only the reading at the edge of it
		// is still there; the older minute is dropped, never written
		assertEquals("nothing older than the minute is held", 1, window.heldCount());
	}

	@Test
	public void aReadingAfterTheMomentIsWrittenAndTheOlderOneIsNotWrittenTwice()
	{
		SaveWindow window = new SaveWindow();
		window.offer(new One(S - 1000L));
		long[] written = moments(window.moment(S));
		assertArrayEquals(new long[]{S - 1000L}, written);
		assertTrue("inside the window after the moment", window.offer(new One(S + 1000L)));
		assertFalse("past the window", window.offer(new One(S + 61000L)));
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
			window.offer(new One(t));
		}
		assertEquals("the first window", 30, moments(window.moment(S)).length);
		for (long t = S + 1000L; t <= S + 30000L; t += 1000L)
		{
			window.offer(new One(t));
		}
		// the second mark is inside the first window: nothing is written twice
		assertEquals("the merged window", 0, moments(window.moment(S + 20000L)).length);
		assertEquals("and one window is open", 1, window.windowCount());
	}

	@Test
	public void aWholeMinuteAtFortyAnswersASecondIsKept()
	{
		SaveWindow window = new SaveWindow();
		for (int i = 0; i < SaveWindow.MAX_HELD + 500; i++)
		{
			window.offer(new One(S + i * 25L));
		}
		// the readings are older than a minute apart from the last minute's worth, so
		// the minute decides and not the cap
		long moment = S + (SaveWindow.MAX_HELD + 500) * 25L;
		long[] written = moments(window.moment(moment));
		assertEquals("a whole minute at forty a second", 2400, written.length);
		assertEquals("and in time order", written[written.length - 1],
			written[0] + (written.length - 1) * 25L);
	}

	@Test
	public void theCapHoldsWhenTheAnswersComeFasterThanAMinuteAllows()
	{
		SaveWindow window = new SaveWindow();
		// ten thousand answers within one second: the cap decides, not the minute
		for (int i = 0; i < 10000; i++)
		{
			window.offer(new One(S + i));
		}
		assertEquals("no more than the cap", SaveWindow.MAX_HELD, window.heldCount());
	}
}
