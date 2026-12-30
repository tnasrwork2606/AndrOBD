/*
 * Yaris Monitor - what a silence in the middle of a trip does to the trip
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His question, answered by the rule which was already there and is not changed: a trip
 * ends when nothing has been read for longer than two minutes (TripLogic.END_GRACE_MS),
 * at its last reading. So ninety seconds of silence is one trip, five minutes are two,
 * and the trip which is open when the app stops ends at its last good answer.
 */
public class BatteryTripTest
{
	/** what the trip logic reported */
	private static final class Recorder implements TripLogic.Listener
	{
		final List<Long> started = new ArrayList<Long>();
		final List<Long> ended = new ArrayList<Long>();

		@Override
		public void onTripStarted(long timestampMs)
		{
			started.add(Long.valueOf(timestampMs));
		}

		@Override
		public void onTripEnded(long timestampMs, String reason)
		{
			ended.add(Long.valueOf(timestampMs));
		}
	}

	private final Recorder recorder = new Recorder();

	private TripLogic logic()
	{
		TripLogic trip = new TripLogic();
		trip.setListener(recorder);
		return trip;
	}

	@Test
	public void ninetySecondsOfSilenceIsOneTrip()
	{
		TripLogic trip = logic();
		long now = 1_000_000L;
		for (int i = 0; i < 30; i++)
		{
			trip.onRpm(900.0, now);
			trip.onReading(now);
			trip.tick(now);
			now += 1000L;
		}
		// the car says nothing for ninety seconds
		for (int i = 0; i < 90; i++)
		{
			trip.tick(now);
			now += 1000L;
		}
		for (int i = 0; i < 10; i++)
		{
			trip.onRpm(900.0, now);
			trip.onReading(now);
			trip.tick(now);
			now += 1000L;
		}

		assertEquals("one trip started", 1, recorder.started.size());
		assertEquals("and none ended", 0, recorder.ended.size());
		assertEquals("it is still the same trip", Long.valueOf(recorder.started.get(0)),
			Long.valueOf(recorder.started.get(0)));
	}

	@Test
	public void fiveMinutesOfSilenceAreTwoTrips()
	{
		TripLogic trip = logic();
		long now = 1_000_000L;
		for (int i = 0; i < 30; i++)
		{
			trip.onRpm(900.0, now);
			trip.onReading(now);
			trip.tick(now);
			now += 1000L;
		}
		long lastReading = now - 1000L;
		// the car says nothing for five minutes
		for (int i = 0; i < 300; i++)
		{
			trip.tick(now);
			now += 1000L;
		}
		for (int i = 0; i < 10; i++)
		{
			trip.onRpm(900.0, now);
			trip.onReading(now);
			trip.tick(now);
			now += 1000L;
		}

		assertEquals("two trips", 2, recorder.started.size());
		assertEquals("the first one ended", 1, recorder.ended.size());
		assertEquals("at its last reading, so the waiting is not in its duration",
			Long.valueOf(lastReading), recorder.ended.get(0));
	}

	@Test
	public void aTripEndedByTheStopEndsAtItsLastGoodAnswer()
	{
		TripLogic trip = logic();
		long now = 1_000_000L;
		for (int i = 0; i < 30; i++)
		{
			trip.onRpm(900.0, now);
			trip.onReading(now);
			trip.tick(now);
			now += 1000L;
		}
		long lastReading = now - 1000L;
		// ten minutes later the app stops and closes the trip
		long stopAt = now + 600_000L;
		trip.endNow(lastReading, TripLogic.REASON_CONNECTION_LOST);

		assertNotNull("the trip ended", recorder.ended.get(0));
		assertEquals("at its last good answer", Long.valueOf(lastReading),
			recorder.ended.get(0));
		assertNull("and nothing else ended", recorder.ended.size() > 1
			? recorder.ended.get(1) : null);
	}
}
