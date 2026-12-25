/*
 * Yaris Monitor - the stepped cleanup of old readings
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The cleanup of old readings, one trip per step.
 * <p>
 * Rolling a trip up and pruning it used to run inside {@link TripStore#open()},
 * which is the moment a trip starts: the first readings of that trip waited for
 * the whole cleanup and the ones which came before the listener was attached
 * were lost. Now the trip service runs this one step at a time, between ticks.
 * <p>
 * The rules are here, away from the thread and the database, so they can be
 * tested: a step never runs while a trip is being recorded, unless the last full
 * cleanup is more than seven days old, and a finished cleanup is not repeated
 * the same day.
 */
public final class TripCleanup
{
	/** how long the next step waits while a trip is being recorded */
	public static final long TRIP_PAUSE_MS = 60000L;

	/** a cleanup which has not finished for this long may run during a trip */
	public static final long STALE_MS = 7L * 24L * 60L * 60L * 1000L;

	/** the cleanup of this day is already finished */
	public static final int STEP_IDLE = 0;
	/** a trip is being recorded: no step now, try again later */
	public static final int STEP_WAIT = 1;
	/** one trip was cleaned: the next step may run at once */
	public static final int STEP_NEXT = 2;
	/** there is nothing left to clean */
	public static final int STEP_DONE = 3;

	/** what a step needs, from the store and the recorder */
	public interface Steps
	{
		/** @return the current time */
		long now();

		/** @return true while a trip is being recorded */
		boolean tripRecording();

		/**
		 * @param dayMs the start of a day
		 * @return true when the cleanup of that day is finished
		 */
		boolean doneOn(long dayMs);

		/** @return when the last full cleanup finished, or 0 */
		long lastDoneMs();

		/**
		 * @param thresholdMs readings older than this are cleaned
		 * @return the oldest trip with readings to clean, or 0
		 */
		long oldestTripToClean(long thresholdMs);

		/**
		 * @param tripId the trip to roll up and prune
		 * @param thresholdMs readings older than this are cleaned
		 */
		void cleanOneTrip(long tripId, long thresholdMs);

		/** @param dayMs the start of the day the cleanup finished on */
		void markDone(long dayMs);
	}

	private final Steps steps;

	/** the trips this run has already cleaned, so one run never does one twice */
	private final java.util.Set<Long> cleaned = new java.util.HashSet<Long>();

	public TripCleanup(Steps steps)
	{
		this.steps = steps;
	}

	/** @param tripId a trip @return true when this run has cleaned it already */
	boolean wasCleaned(long tripId)
	{
		return cleaned.contains(Long.valueOf(tripId));
	}

	/** @param nowMs a moment @return the start of its day */
	public static long dayOf(long nowMs)
	{
		return nowMs - (nowMs % (24L * 60L * 60L * 1000L));
	}

	/**
	 * Run one step: at most one trip is rolled up and pruned.
	 *
	 * @return what the caller does next, one of the STEP_ constants
	 */
	public int step()
	{
		long now = steps.now();
		long today = dayOf(now);
		if (steps.doneOn(today))
		{
			return STEP_IDLE;
		}
		long lastDone = steps.lastDoneMs();
		boolean stale = lastDone == 0L || now - lastDone > STALE_MS;
		if (steps.tripRecording() && !stale)
		{
			return STEP_WAIT;
		}
		long threshold = ReadingRetention.cutoffMs(now);
		long trip = steps.oldestTripToClean(threshold);
		if (trip == 0L || wasCleaned(trip))
		{
			// nothing left, or the same trip again: a trip which only has the kept
			// readings near a mark is finished, and this run has done its part
			steps.markDone(today);
			return STEP_DONE;
		}
		steps.cleanOneTrip(trip, threshold);
		cleaned.add(Long.valueOf(trip));
		// while a trip is being recorded and the cleanup is stale, one step a minute:
		// posting the next step at once ran them one after another and took the whole
		// cleanup out of the recording
		return steps.tripRecording() ? STEP_WAIT : STEP_NEXT;
	}
}
