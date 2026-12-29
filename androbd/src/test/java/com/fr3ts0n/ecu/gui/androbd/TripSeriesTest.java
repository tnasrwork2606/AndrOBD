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
		/* His K7 formula, in his numbers: at a usual distance of 200 ms, three times
		   is 600 ms, the cap is max(15 s, 300 ms) = 15 s, so the inner part is 600 ms
		   and the floor of three seconds wins. */
		assertEquals("the floor of three seconds", 3000L, limit);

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

	/** a series of ten readings every step, then one silence, then ten more */
	private static TripSeries.Variable withSilence(long step, long silenceMs)
	{
		List<TripSeries.Sample> samples = fast(10, step, START);
		long resume = START + 9 * step + silenceMs;
		for (int i = 0; i < 10; i++)
		{
			samples.add(new TripSeries.Sample(resume + i * step, 0x0D, 0, 50.0));
		}
		return variable(samples, 0x0D, 0);
	}

	@Test
	public void hisNumbersForAFastLinkOfAQuarterOfASecond()
	{
		/* His K7 table, first line: usual 0.25 s gives a limit of 3 s. One late
		   answer after 2 s is joined; 11 s, 30 s and 60 s are gaps. */
		assertEquals("limit at 250 ms", 3000L, withSilence(250L, 0L).gapMs());
		assertEquals("one late answer of two seconds is joined", 1,
			withSilence(250L, 2000L).segments(START, START + 60000L).size());
		assertEquals("eleven seconds is a gap", 2,
			withSilence(250L, 11000L).segments(START, START + 60000L).size());
		assertEquals("thirty seconds is a gap", 2,
			withSilence(250L, 30000L).segments(START, START + 90000L).size());
		assertEquals("sixty seconds is a gap", 2,
			withSilence(250L, 60000L).segments(START, START + 120000L).size());
	}

	@Test
	public void hisNumbersForATwoSecondVariable()
	{
		// second line: usual 2 s gives 6 s, so 5 s is joined and 7 s is a gap
		assertEquals("limit at 2 s", 6000L, withSilence(2000L, 0L).gapMs());
		assertEquals("five seconds is joined", 1,
			withSilence(2000L, 5000L).segments(START, START + 60000L).size());
		assertEquals("seven seconds is a gap", 2,
			withSilence(2000L, 7000L).segments(START, START + 60000L).size());
	}

	@Test
	public void hisNumbersForAnElevenSecondVariable()
	{
		// third line: usual 11 s gives max(15 s, 16.5 s) = 16.5 s, so 11 s is joined
		// and a silence of 60 s is a gap
		assertEquals("limit at 11 s", 16500L, withSilence(11000L, 0L).gapMs());
		assertEquals("its own readings are joined", 1,
			withSilence(11000L, 0L).segments(START, START + 120000L).size());
		assertEquals("a silence of a minute is a gap", 2,
			withSilence(11000L, 60000L).segments(START, START + 240000L).size());
	}

	@Test
	public void hisNumbersForAThirtySecondVariable()
	{
		// fourth line: usual 30 s gives max(15 s, 45 s) = 45 s, so 30 s is joined
		assertEquals("limit at 30 s", 45000L, withSilence(30000L, 0L).gapMs());
		assertEquals("its own readings are joined", 1,
			withSilence(30000L, 0L).segments(START, START + 300000L).size());
		assertEquals("a silence of a minute is a gap", 2,
			withSilence(30000L, 60000L).segments(START, START + 300000L).size());
	}

	@Test
	public void aRegularSeriesIsNeverCutWhateverItsSpacing()
	{
		/* The Honda question, with numbers: the limit is a multiple of this
		   variable's own usual distance, and a usual distance is at most the spacing
		   it is measured from, so a regular series can never be cut by any of these
		   rules - not by 2.5 x with a three second floor either. A line cut into
		   dashes therefore means the readings of that variable were NOT regular: some
		   silence between them was longer than the limit. */
		long[] spacings = {250L, 1000L, 2500L, 5000L, 11000L, 30000L};
		for (long spacing : spacings)
		{
			TripSeries.Variable regular = withSilence(spacing, 0L);
			assertEquals("a regular series every " + spacing + " ms is one line", 1,
				regular.segments(START, START + 20 * spacing).size());
		}
		// and an uneven series is what cuts: mostly 250 ms with a four second silence
		assertEquals("uneven readings are cut", 2,
			withSilence(250L, 4000L).segments(START, START + 60000L).size());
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
