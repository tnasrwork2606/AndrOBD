package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * His K3: the stall log must not show 0.0 when nothing is running.
 * <p>
 * The last rate is kept in the store's meta, so a second store of the same
 * database reads it and it survives a restart of the app. A zero is never kept,
 * and it is written at most once a minute.
 */
public class RateMemoTest
{
	/** the meta of one store */
	private static final class Meta implements RateMemo.Meta
	{
		final Map<String, String> values = new HashMap<String, String>();

		@Override
		public String get(String key)
		{
			return values.get(key);
		}

		@Override
		public void set(String key, String value)
		{
			values.put(key, value);
		}
	}

	@Test
	public void aSecondStoreReadsWhatTheFirstOneSaved()
	{
		Meta database = new Meta();
		RateMemo first = new RateMemo(database);
		assertTrue("saved", first.save(38.1, "BMW", 1_700_000_000_000L));
		// another store of the same database, as the stall log opens it
		RateMemo second = new RateMemo(database);
		String[] read = second.read();
		assertNotNull("the second store sees it", read);
		assertEquals("38.1", read[0]);
		assertEquals("BMW", read[1]);
		assertEquals("1700000000000", read[2]);
	}

	@Test
	public void theValueSurvivesARestart()
	{
		Meta database = new Meta();
		new RateMemo(database).save(4.2, "Honda", 1_700_000_100_000L);
		// the app was closed and opened again: the store is a new object, the
		// database is the same one
		String[] read = new RateMemo(database).read();
		assertNotNull("the value was saved before the restart", read);
		assertEquals("4.2", read[0]);
		assertEquals("Honda", read[1]);
	}

	@Test
	public void aZeroIsNeverSaved()
	{
		Meta database = new Meta();
		RateMemo memo = new RateMemo(database);
		assertFalse("a zero is not written", memo.save(0.0, "Yaris", 1_700_000_000_000L));
		assertNull("and nothing appears", memo.read());
		assertFalse("a negative is not written either", memo.save(-1.0, "Yaris", 1L));
		assertNull(memo.read());
	}

	@Test
	public void itIsWrittenAtMostOnceAMinute()
	{
		long now = 1_700_000_000_000L;
		assertTrue("the first value is written", RateMemo.due(now, 0L));
		assertFalse("not again at once", RateMemo.due(now + 1000L, now));
		assertFalse("nor after half a minute", RateMemo.due(now + 30_000L, now));
		assertTrue("but after a minute", RateMemo.due(now + 60_000L, now));
	}

	@Test
	public void aStoreWhichNeverMeasuredShowsNoLine()
	{
		assertEquals("no line at all", "", StallLog.lastLine(new RateMemo(new Meta()).read()));
	}
}
