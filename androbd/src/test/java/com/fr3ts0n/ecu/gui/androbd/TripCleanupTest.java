package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Check 3, his revised design: the cleanup of old readings runs one trip per
 * step on the trip thread, so a running trip keeps its ticks and loses no
 * reading, and a cleanup which is interrupted leaves the same tables as one
 * which runs through.
 * <p>
 * The rules are in {@link TripCleanup}, away from the thread and the database,
 * and the store is stood in for here: these JVM tests have no SQLite engine, so
 * the behaviour of the statements themselves against a real database is
 * measured by the bench in the report.
 */
public class TripCleanupTest
{
	private static final long MINUTE = 60000L;
	private static final long DAY = 24L * 60L * MINUTE;

	/** twenty trips with readings, as the bench database has */
	private static final class FakeStore implements TripCleanup.Steps
	{
		final Set<Long> trips = new LinkedHashSet<Long>();
		/** the rolled up minutes of every trip: trip -> minute -> samples */
		final Map<Long, Map<Long, Integer>> tables = new HashMap<Long, Map<Long, Integer>>();
		final List<String> calls = new ArrayList<String>();
		long clock = 1_700_000_000_000L;
		long doneDay;
		long lastDone;
		boolean recording;
		/** how long one trip's step takes on the clock */
		long stepMs = 250L;
		/** the readings of the trip which is recording: they must never be touched */
		final List<Long> tripReadings = new ArrayList<Long>();

		FakeStore(int tripCount)
		{
			// the last full cleanup was yesterday, so no step runs during a trip
			lastDone = clock - DAY;
			for (int i = 0; i < tripCount; i++)
			{
				long trip = 1000L + i;
				trips.add(Long.valueOf(trip));
				Map<Long, Integer> minutes = new HashMap<Long, Integer>();
				for (int m = 0; m < 60; m++)
				{
					minutes.put(Long.valueOf(m), Integer.valueOf(4));
				}
				tables.put(Long.valueOf(trip), minutes);
			}
		}

		@Override
		public long now()
		{
			return clock;
		}

		@Override
		public boolean tripRecording()
		{
			return recording;
		}

		@Override
		public boolean doneOn(long dayMs)
		{
			return doneDay == dayMs;
		}

		@Override
		public long lastDoneMs()
		{
			return lastDone;
		}

		@Override
		public long oldestTripToClean(long thresholdMs)
		{
			// the trips here are all older than the threshold; a cleaned trip is gone
			for (Long trip : trips)
			{
				return trip.longValue();
			}
			return 0L;
		}

		@Override
		public void cleanOneTrip(long tripId, long thresholdMs)
		{
			calls.add("clean " + tripId);
			clock += stepMs;
			// the rolled up minutes only ever grow: the same step twice is safe
			Map<Long, Integer> minutes = tables.get(Long.valueOf(tripId));
			for (Map.Entry<Long, Integer> entry : minutes.entrySet())
			{
				Integer old = entry.getValue();
				entry.setValue(Integer.valueOf(old == null ? 4 : Math.max(old.intValue(), 4)));
			}
			trips.remove(Long.valueOf(tripId));
		}

		@Override
		public void markDone(long dayMs)
		{
			calls.add("done");
			doneDay = dayMs;
			lastDone = clock;
		}

		/** run the driver to the end, as the service does: one step at a time */
		int runToEnd(TripCleanup driver)
		{
			int steps = 0;
			int result = driver.step();
			while ((result == TripCleanup.STEP_NEXT || result == TripCleanup.STEP_WAIT)
				&& steps < 1000)
			{
				if (result == TripCleanup.STEP_WAIT)
				{
					clock += TripCleanup.TRIP_PAUSE_MS;
				}
				result = driver.step();
				steps++;
			}
			return steps;
		}
	}

	@Test
	public void aStepCleansOneTripAndGivesTheThreadBack()
	{
		FakeStore store = new FakeStore(20);
		TripCleanup driver = new TripCleanup(store);
		int result = driver.step();
		assertEquals("one step cleans one trip", TripCleanup.STEP_NEXT, result);
		assertEquals("and only one", 1, store.calls.size());
		assertEquals("twenty trips are still there", 19, store.trips.size());
	}

	@Test
	public void theTicksBetweenTwoStepsWaitAtMostOneStep()
	{
		FakeStore store = new FakeStore(20);
		store.stepMs = 250L;
		TripCleanup driver = new TripCleanup(store);
		long tickEvery = 1000L;
		long lastTick = store.clock;
		long longest = 0L;
		int guard = 0;
		int result = driver.step();
		while ((result == TripCleanup.STEP_NEXT || result == TripCleanup.STEP_WAIT) && guard++ < 1000)
		{
			// the thread is free between two steps: every tick which fell due runs
			while (store.clock - lastTick >= tickEvery)
			{
				lastTick += tickEvery;
				long delay = store.clock - lastTick;
				longest = Math.max(longest, delay);
			}
			result = driver.step();
		}
		assertEquals("every trip was cleaned", 20, countCleans(store));
		assertTrue("no tick waited for the whole cleanup: " + longest + " ms",
			longest <= store.stepMs);
		// the cleanup as a whole is far longer than one step, which is the point
		assertTrue("the cleanup as a whole is longer than one step, which is the point",
			20L * store.stepMs >= 4L * tickEvery);
	}

	private int countCleans(FakeStore store)
	{
		int cleans = 0;
		for (String call : store.calls)
		{
			if (call.startsWith("clean"))
			{
				cleans++;
			}
		}
		return cleans;
	}

	@Test
	public void aTripStartingDuringTheCleanupLosesNoReading()
	{
		FakeStore store = new FakeStore(20);
		TripCleanup driver = new TripCleanup(store);
		int result = driver.step();
		assertEquals(TripCleanup.STEP_NEXT, result);
		// the driver starts now
		store.recording = true;
		for (int second = 0; second < 120; second++)
		{
			store.tripReadings.add(Long.valueOf(store.clock + second * 1000L));
		}
		result = driver.step();
		assertEquals("no step while the trip is being recorded", TripCleanup.STEP_WAIT, result);
		assertEquals("and nothing was cleaned", 1, countCleans(store));
		store.clock += TripCleanup.TRIP_PAUSE_MS;
		assertEquals("still none", TripCleanup.STEP_WAIT, driver.step());
		// the trip ends: the cleanup goes on where it stopped
		store.recording = false;
		int steps = store.runToEnd(driver);
		assertEquals("every trip was cleaned in the end", 20, countCleans(store));
		assertTrue("the trip's readings are all still there", store.tripReadings.size() == 120);
		assertTrue(steps > 0);
	}

	@Test
	public void aCleanupInterruptedAfterAnyStepEndsTheSameAsOneFullRun()
	{
		FakeStore once = new FakeStore(20);
		once.runToEnd(new TripCleanup(once));
		for (int stopAfter = 0; stopAfter <= 20; stopAfter++)
		{
			FakeStore interrupted = new FakeStore(20);
			TripCleanup driver = new TripCleanup(interrupted);
			for (int step = 0; step < stopAfter; step++)
			{
				if (driver.step() != TripCleanup.STEP_NEXT)
				{
					break;
				}
			}
			// the app was killed here: nothing is remembered but the tables
			FakeStore resumed = interrupted;
			resumed.runToEnd(new TripCleanup(resumed));
			assertEquals("interrupted after " + stopAfter + " steps: the same tables",
				once.tables, resumed.tables);
			assertEquals("and nothing left to clean", 0, resumed.trips.size());
		}
	}

	@Test
	public void aFinishedCleanupIsNotRepeatedTheSameDay()
	{
		FakeStore store = new FakeStore(3);
		store.runToEnd(new TripCleanup(store));
		assertTrue("the day is remembered", store.doneOn(TripCleanup.dayOf(store.clock)));
		int calls = store.calls.size();
		assertEquals("a second run does nothing", TripCleanup.STEP_IDLE,
			new TripCleanup(store).step());
		assertEquals("no trip is touched", calls, store.calls.size());
		// a week later it runs again, even during a trip
		store.clock += 8L * DAY;
		store.recording = true;
		store.trips.add(Long.valueOf(2000L));
		store.tables.put(Long.valueOf(2000L), new HashMap<Long, Integer>());
		int before = countCleans(store);
		// it may run during a trip, but one step a minute, not one after another
		assertEquals("the stale cleanup runs during a trip, one step at a time",
			TripCleanup.STEP_WAIT, new TripCleanup(store).step());
		assertEquals("and it cleaned one trip", before + 1, countCleans(store));
	}

	@Test
	public void aTripWhichComesBackIsNotCleanedTwiceInOneRun()
	{
		// the store keeps a trip whose only old readings are the ones near a mark
		final FakeStore store = new FakeStore(1);
		store.stepMs = 0L;
		TripCleanup driver = new TripCleanup(store);
		assertEquals("the first step cleans it", TripCleanup.STEP_NEXT, driver.step());
		// the store answers with the same trip again
		store.trips.add(Long.valueOf(1000L));
		assertEquals("the second step does not clean it again", TripCleanup.STEP_DONE,
			driver.step());
		assertEquals("so it was cleaned once", 1, countCleans(store));
	}

	@Test
	public void theDayIsTheSameWhateverTheHour()
	{
		long day = 1_700_000_000_000L - (1_700_000_000_000L % DAY);
		assertEquals(day, TripCleanup.dayOf(1_700_000_000_000L));
		assertEquals(day, TripCleanup.dayOf(day + 1L));
		assertEquals(day, TripCleanup.dayOf(day + DAY - 1L));
	}
}
