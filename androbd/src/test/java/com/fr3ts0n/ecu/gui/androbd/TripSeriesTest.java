package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * The graph rules, driven by readings shaped like a real trip: the fast group
 * answers every 200 ms, the slow group every five seconds.
 */
public class TripSeriesTest
{
	private static final long START = 1_700_000_000_000L;

	private static List<TripSeries.Sample> fast(int count, long stepMs, long from)
	{
		List<TripSeries.Sample> samples = new ArrayList<TripSeries.Sample>();
		for (int i = 0; i < count; i++)
		{
			samples.add(new TripSeries.Sample(from + i * stepMs, 0x0D, 0, 50.0 + (i % 5)));
		}
		return samples;
	}

	private static TripSeries.Variable variable(List<TripSeries.Sample> samples, int pid, int ofs)
	{
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		for (TripSeries.Sample sample : samples)
		{
			if (sample.pid == pid && sample.ofs == ofs)
			{
				points.add(new TripSeries.Point(sample.tsMs, sample.value));
			}
		}
		return TripSeries.variable(pid, ofs, "SPEED", "km/h", points);
	}

	@Test
	public void aDisconnectionIsAGapAndNotALine()
	{
		List<TripSeries.Sample> samples = fast(20, 200L, START);
		// the adapter was gone for ten seconds
		long resume = START + 19 * 200L + 10000L;
		for (int i = 0; i < 20; i++)
		{
			samples.add(new TripSeries.Sample(resume + i * 200L, 0x0D, 0, 50.0));
		}
		TripSeries.Variable speed = variable(samples, 0x0D, 0);

		List<List<TripSeries.Point>> stretches = speed.segments(START, resume + 4000L);
		assertEquals("the disconnection splits the line in two", 2, stretches.size());
		assertTrue("each stretch has its own readings", stretches.get(0).size() >= 19);
	}

	@Test
	public void aSlowVariableIsNotGappedByItsOwnNormalInterval()
	{
		// the slow group answers every five seconds: six seconds is not a gap
		List<TripSeries.Sample> samples = new ArrayList<TripSeries.Sample>();
		for (int i = 0; i < 10; i++)
		{
			samples.add(new TripSeries.Sample(START + i * 5000L, 0x05, 0, 80.0 + i));
		}
		samples.add(new TripSeries.Sample(START + 9 * 5000L + 6000L, 0x05, 0, 90.0));
		TripSeries.Variable coolant = variable(samples, 0x05, 0);

		assertEquals("five seconds is the normal interval", 5000L, coolant.normalIntervalMs());
		// his K7: the limit is three times the usual distance, so 3 x 5000 ms, capped at 15 s
		assertEquals("the gap limit is three times that", 15000L, coolant.gapMs());
		assertEquals("six seconds is no gap for a slow variable", 1,
			coolant.segments(START, START + 60000L).size());
	}

	@Test
	public void theValueAtAMomentIsTheLastOneAtOrBeforeIt()
	{
		List<TripSeries.Sample> samples = fast(10, 200L, START);
		TripSeries.Variable speed = variable(samples, 0x0D, 0);

		TripSeries.ValueAt before = speed.valueAt(START - 1L);
		assertFalse("before the first reading there is no value", before.found);
		assertFalse(before.shows());

		TripSeries.ValueAt exact = speed.valueAt(START + 400L);
		assertTrue(exact.found);
		assertEquals(50.0 + 2, exact.value, 0.001);
		assertEquals(0L, exact.ageMs);
		assertFalse("a fresh reading is shown", exact.stale);

		TripSeries.ValueAt between = speed.valueAt(START + 510L);
		assertEquals("the reading of 400 ms is the one at 510 ms", 50.0 + 2, between.value, 0.001);
		assertEquals(110L, between.ageMs);
		assertFalse("no interpolation, but not stale yet", between.stale);
	}

	@Test
	public void aValueOlderThanTheLimitIsShownAsNothing()
	{
		List<TripSeries.Sample> samples = fast(10, 200L, START);
		TripSeries.Variable speed = variable(samples, 0x0D, 0);
		long limit = speed.gapMs();
		/* His K7 changed this rule: the readings are joined up to three times the
		   usual distance of this variable in this trip, and never further than 15 s.
		   The old floor of three seconds is gone, so this test now checks the rule
		   itself instead of the floor: a 200 ms trip joins up to 600 ms. */
		assertEquals("three times the usual distance", 600L, limit);

		TripSeries.ValueAt fresh = speed.valueAt(START + 9 * 200L + limit - 1L);
		assertFalse("just inside the limit is still shown", fresh.stale);

		TripSeries.ValueAt old = speed.valueAt(START + 9 * 200L + limit + 1L);
		assertTrue(old.found);
		assertTrue("older than the limit is not shown", old.stale);
		assertFalse(old.shows());
	}

	@Test
	public void oneLowSampleIsStillVisibleWhenZoomedOut()
	{
		List<TripSeries.Sample> samples = new ArrayList<TripSeries.Sample>();
		// a minute at 200 ms, and one single reading far below the others
		for (int i = 0; i < 300; i++)
		{
			samples.add(new TripSeries.Sample(START + i * 200L, 0x0D, 0, 90.0));
		}
		samples.set(150, new TripSeries.Sample(START + 150 * 200L, 0x0D, 0, 20.0));
		TripSeries.Variable speed = variable(samples, 0x0D, 0);

		// 60 columns over the whole minute: ten readings per column
		List<TripSeries.Bucket> buckets = speed.buckets(START, START + 60000L, 60);
		boolean sawTheDrop = false;
		for (TripSeries.Bucket bucket : buckets)
		{
			if (!bucket.empty && bucket.min < 30.0 && bucket.max > 80.0)
			{
				sawTheDrop = true;
			}
		}
		assertTrue("the single low reading keeps its own minimum", sawTheDrop);
	}

	@Test
	public void theBucketOfAReadingKnowsItsCount()
	{
		List<TripSeries.Sample> samples = fast(100, 200L, START);
		TripSeries.Variable speed = variable(samples, 0x0D, 0);
		List<TripSeries.Bucket> buckets = speed.buckets(START, START + 20000L, 20);
		int total = 0;
		for (TripSeries.Bucket bucket : buckets)
		{
			total += bucket.count;
		}
		assertEquals("every reading is in exactly one column", 100, total);
	}

	@Test
	public void aSilenceOfOneSecondOnAFastLinkIsABreak()
	{
		/* His K7: join up to three times the usual distance, and at most 15 s. On his
		   ~4 answers/s link the usual distance is 250 ms, so three times is 750 ms and
		   a one second silence is a break. The old rule had a floor of three seconds
		   and joined it - that floor is what he asked to remove. */
		List<TripSeries.Sample> samples = fast(10, 250L, START);
		long resume = START + 9 * 250L + 1000L;
		for (int i = 0; i < 10; i++)
		{
			samples.add(new TripSeries.Sample(resume + i * 250L, 0x0D, 0, 50.0));
		}
		TripSeries.Variable speed = variable(samples, 0x0D, 0);
		assertEquals("three times 250 ms is 750 ms", 750L, speed.gapMs());
		assertEquals("so a one second silence breaks the line", 2,
			speed.segments(START, resume + 3000L).size());
	}

	@Test
	public void aSlowCarStillJoinsItsOwnReadings()
	{
		// the Honda: readings about 2.5 s apart, so three times that is 7.5 s and its
		// own readings are joined instead of being cut into dashes
		List<TripSeries.Sample> samples = fast(10, 2500L, START);
		TripSeries.Variable speed = variable(samples, 0x0D, 0);
		assertEquals("three times 2.5 s", 7500L, speed.gapMs());
		assertEquals("one line, not dashes", 1, speed.segments(START, START + 25000L).size());
	}

	@Test
	public void aSilenceLongerThanFifteenSecondsIsAlwaysAGap()
	{
		List<TripSeries.Sample> samples = fast(10, 2500L, START);
		long resume = START + 9 * 2500L + 20000L;
		for (int i = 0; i < 10; i++)
		{
			samples.add(new TripSeries.Sample(resume + i * 2500L, 0x0D, 0, 50.0));
		}
		TripSeries.Variable speed = variable(samples, 0x0D, 0);
		assertEquals("three times 2.5 s is 7.5 s, well under the 15 s cap", 7500L,
			speed.gapMs());
		assertEquals("so a 20 s silence breaks it", 2,
			speed.segments(START, resume + 25000L).size());
	}
}
