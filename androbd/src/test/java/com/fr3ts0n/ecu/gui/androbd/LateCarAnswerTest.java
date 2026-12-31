/*
 * Yaris Monitor - a trip which gets its car late belongs to it whole
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * His A after b14: "If the car becomes known during a trip, or I answer the question later,
 * the whole trip goes to that car, from its first reading."
 * <p>
 * The first half is behaviour: the answer moves the trip by its id, so the part which was
 * driven before the answer goes with it. The second half is the store: moving a trip moves
 * everything which belongs to it, from the moment it started to the moment it ended, which
 * is checked where the statements are.
 */
public class LateCarAnswerTest
{
	private static final long BMW = 2L;
	private static final long TRIP = 7L;
	private static final long START = 1_700_000_000_000L;
	private static final String FINGERPRINT = "ISO 15765-4|18DAF111|BE3FA813|80000000";

	/** the store, as the app uses it */
	private static final class FakeStore implements CarAnswerStore
	{
		final Map<Long, Long> tripCar = new LinkedHashMap<Long, Long>();
		final List<Long> moved = new ArrayList<Long>();
		CarQuestion questions = new CarQuestion();

		@Override
		public long runningTripId()
		{
			return TRIP;
		}

		@Override
		public long carOfTrip(long tripId)
		{
			Long car = tripCar.get(Long.valueOf(tripId));
			return car == null ? 0L : car.longValue();
		}

		@Override
		public CarQuestion openQuestions()
		{
			return questions;
		}

		@Override
		public void saveQuestions(CarQuestion newQuestions)
		{
			questions = newQuestions;
		}

		@Override
		public void moveTripToCar(long tripId, long carId)
		{
			moved.add(Long.valueOf(tripId));
			tripCar.put(Long.valueOf(tripId), Long.valueOf(carId));
		}

		@Override
		public void setCarFingerprint(long carId, String fingerprint)
		{
			// the fingerprint is not what this test is about
		}

		@Override
		public void selectCar(long carId)
		{
			// and neither is the selected car
		}
	}

	private static String source(String path)
	{
		File file = new File(path);
		if (!file.isFile())
		{
			file = new File("../" + path);
		}
		try
		{
			return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
		}
		catch (java.io.IOException failure)
		{
			throw new IllegalStateException("cannot read " + file.getAbsolutePath(), failure);
		}
	}

	@Test
	public void theAnswerMovesTheTripFromItsFirstReading()
	{
		FakeStore store = new FakeStore();
		// the trip began with no car, and the question was saved with its start
		store.tripCar.put(Long.valueOf(TRIP), Long.valueOf(0L));
		store.questions.add(TRIP, START, FINGERPRINT);

		CarAnswer.Result result = CarAnswer.apply(store, TRIP, BMW);

		assertTrue("the answer moved the trip", result.moved);
		assertEquals("the whole trip is the BMW's", BMW, store.carOfTrip(TRIP));
		assertEquals("it was moved by its id, so every reading it holds goes with it",
			1, store.moved.size());
		assertEquals("and the id is the trip, not the moment of the answer",
			Long.valueOf(TRIP), store.moved.get(0));
		assertNotNull("the question is answered", store.questions);
		assertTrue("and gone", store.questions.isEmpty());
	}

	@Test
	public void movingATripMovesEverythingInItsSpan()
	{
		String store = source("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/TripStore.java");
		int move = store.indexOf("public synchronized void moveTripToCar(long tripId, long carId)");
		assertTrue("the move is in the store", move >= 0);
		int end = store.indexOf("\n\t}", move);
		String body = store.substring(move, end < 0 ? store.length() : end);

		assertTrue("the trip row takes the car: " + body,
			body.contains("database.update(YarisSchema.T_TRIP"));
		assertTrue("its fault reads go with it", body.contains("T_FAULT_READ"));
		assertTrue("its throttle events go with it", body.contains("T_THROTTLE_EVENT"));
		assertTrue("and everything recorded between its start and its end: " + body,
			body.contains("T_APP_EVENT") && body.contains("started_ms")
				&& body.contains("ended_ms"));
	}

	/**
	 * His A after b14: "If the car cannot be recognised for any reason, ask me." A car which
	 * answered nothing has no fingerprint, and that is the same as a fingerprint which
	 * matches no car: the question is asked, and until it is answered the trip has no car.
	 */
	@Test
	public void aCarWhichCannotBeRecognisedIsAskedAbout()
	{
		FakeStore store = new FakeStore();
		store.tripCar.put(Long.valueOf(TRIP), Long.valueOf(0L));

		// a car which answered nothing has no fingerprint, so no car matches it
		CarChoice choice = CarChoice.of(java.util.Collections.<Long>emptyList());
		assertTrue("an empty fingerprint asks", choice.asks());
		assertEquals("and no car is chosen", 0L, choice.carId);

		String service = source("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/TripService.java");
		assertTrue("the app asks when the answers never came: " + service,
			service.contains("askWhichCar(\"\")"));
		assertTrue("and it asks in the same place as a fingerprint which matches nothing",
			service.contains("askWhichCar(fingerprint)"));
	}
}
