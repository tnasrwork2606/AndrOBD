package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The 90 day cleanup keeps the raw readings around every mark.
 */
public class ReadingRetentionTest
{
	private static final long DAY = 24L * 60L * 60L * 1000L;
	private static final long START = 1_700_000_000_000L;

	@Test
	public void readingsAroundAMarkSurviveTheCleanup()
	{
		long now = START + 200L * DAY;
		long cutoff = now - YarisSchema.RAW_RETENTION_MS;
		long mark = cutoff - 30L * DAY;
		long[] marks = {mark};

		assertTrue("two minutes before the mark stays",
			ReadingRetention.keepRaw(mark - 2L * 60L * 1000L, cutoff, marks));
		assertTrue("two minutes after the mark stays",
			ReadingRetention.keepRaw(mark + 2L * 60L * 1000L, cutoff, marks));
		assertFalse("three minutes before the mark is rolled up",
			ReadingRetention.keepRaw(mark - 3L * 60L * 1000L, cutoff, marks));
		assertFalse("three minutes after the mark is rolled up",
			ReadingRetention.keepRaw(mark + 3L * 60L * 1000L, cutoff, marks));
	}

	@Test
	public void aRecentReadingIsAlwaysKept()
	{
		long now = START;
		long cutoff = now - YarisSchema.RAW_RETENTION_MS;
		assertTrue(ReadingRetention.keepRaw(now - 1000L, cutoff, new long[0]));
		assertFalse("nothing near a mark keeps an old reading",
			ReadingRetention.keepRaw(cutoff - 1000L, cutoff, new long[0]));
	}

	@Test
	public void theCleanupLimitIsAWholeMinute()
	{
		long now = START + 200L * DAY + 10_000L;
		long cutoff = ReadingRetention.cutoffMs(now);
		assertEquals("the limit is a whole minute", 0L,
			cutoff % ReadingRetention.CUTOFF_STEP_MS);
		assertEquals("two runs in the same minute use the same limit", cutoff,
			ReadingRetention.cutoffMs(now + 20_000L));
		assertTrue("a reading just after the limit is kept",
			ReadingRetention.keepRaw(cutoff + 1L, cutoff, new long[0]));
		assertFalse("a reading just before it is rolled up",
			ReadingRetention.keepRaw(cutoff - 1L, cutoff, new long[0]));
	}

	@Test
	public void aTripWithoutMarksRollsUpAsBefore()
	{
		long cutoff = START;
		assertFalse(ReadingRetention.nearMark(START - DAY, null));
		assertFalse(ReadingRetention.keepRaw(START - DAY, cutoff, null));
	}
}
