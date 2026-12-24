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
		assertEquals("the gap limit is 2.5 times that", 12500L, coolant.gapMs());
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
		assertTrue("the limit is at least three seconds", limit >= TripSeries.MIN_GAP_MS);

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
}
