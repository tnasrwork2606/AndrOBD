package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The answer to "which car is this?" works without the service too.
 * <p>
 * His review: answerCarQuestion needed TripService.instance, and applyCarAnswer
 * returned when there was no recorder, so an answer given at home did nothing: the
 * dialog closed, the trip did not move, the question stayed and came back. The work
 * is one function on the store now, and it is tested here without a service.
 */
public class CarAnswerTest
{
	private static final String FINGERPRINT = "6|00=BE3EA813|20=9005B015|40=7ADC0001";
	private static final long YARIS = 1L;
	private static final long BMW = 2L;

	/** the store the answer needs, in memory */
	private static final class FakeStore implements CarAnswerStore
	{
		final Map<Long, Long> tripCar = new LinkedHashMap<Long, Long>();
		final Map<Long, String> fingerprints = new LinkedHashMap<Long, String>();
		final List<Long> selected = new ArrayList<Long>();
		CarQuestion questions = new CarQuestion();
		long runningTripId;
		boolean failMove;

		@Override
		public long runningTripId()
		{
			return runningTripId;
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
			if (failMove)
			{
				throw new TripStore.Unavailable("the old data is kept", null);
			}
			tripCar.put(Long.valueOf(tripId), Long.valueOf(carId));
		}

		@Override
		public void setCarFingerprint(long carId, String fingerprint)
		{
			fingerprints.put(Long.valueOf(carId), fingerprint);
		}

		@Override
		public void selectCar(long carId)
		{
			selected.add(Long.valueOf(carId));
		}
	}

	private static FakeStore atHome()
	{
		FakeStore store = new FakeStore();
		store.runningTripId = 0L;
		store.tripCar.put(Long.valueOf(7L), Long.valueOf(YARIS));
		store.questions.add(7L, 1_700_000_000_000L, FINGERPRINT);
		return store;
	}

	@Test
	public void anAnswerAtHomeMovesTheTripAndClearsTheQuestion()
	{
		FakeStore store = atHome();
		CarAnswer.Result result = CarAnswer.apply(store, 7L, BMW);
		assertTrue("the trip moved", result.moved);
		assertEquals("to the car he chose", BMW, store.carOfTrip(7L));
		assertEquals("the car remembers the fingerprint", FINGERPRINT,
			store.fingerprints.get(Long.valueOf(BMW)));
		assertTrue("and the question is gone", store.questions.isEmpty());
		assertFalse("nothing else is open", result.more);
		assertEquals("with nothing connected the pages follow the car", 1, store.selected.size());
	}

	@Test
	public void twoQuestionsAreAnsweredOneAfterTheOther()
	{
		FakeStore store = atHome();
		store.tripCar.put(Long.valueOf(9L), Long.valueOf(YARIS));
		store.questions.add(9L, 1_700_000_100_000L, "7|00=88180011|20=-|40=-");

		CarAnswer.Result first = CarAnswer.apply(store, 7L, BMW);
		assertTrue("the first is answered", first.moved);
		assertTrue("and the other one is still open", first.more);
		assertEquals("one question left", 1, store.questions.size());

		CarAnswer.Result second = CarAnswer.apply(store, 9L, YARIS);
		assertTrue("the second is answered too", second.moved);
		assertFalse("nothing is left", second.more);
		assertTrue("the database has no question", store.questions.isEmpty());
	}

	@Test
	public void aFailedMoveKeepsTheQuestion()
	{
		FakeStore store = atHome();
		store.failMove = true;
		try
		{
			CarAnswer.apply(store, 7L, BMW);
			assertTrue("the failure must reach the page", false);
		}
		catch (TripStore.Unavailable expected)
		{
			assertEquals("the trip did not move", YARIS, store.carOfTrip(7L));
			assertFalse("and the question is still there", store.questions.isEmpty());
			assertNull("no fingerprint was written", store.fingerprints.get(Long.valueOf(BMW)));
		}
	}

	@Test
	public void anOlderTripDoesNotTakeTheCarOfNow()
	{
		FakeStore store = atHome();
		store.runningTripId = 11L;
		store.tripCar.put(Long.valueOf(11L), Long.valueOf(YARIS));

		CarAnswer.Result result = CarAnswer.apply(store, 7L, BMW);
		assertTrue("the old trip moved", result.moved);
		assertFalse("but it is not the running trip", result.running);
		assertTrue("so the pages keep their car", store.selected.isEmpty());
	}

	@Test
	public void aTripMovedByHandHasNoQuestionLeft()
	{
		FakeStore store = atHome();
		store.questions.add(9L, 1_700_000_100_000L, "7|00=88180011|20=-|40=-");
		CarAnswer.forget(store, 7L);
		assertEquals("only that trip's question went", 1, store.questions.size());
		assertEquals("and the other one stayed", 9L, store.questions.first().tripId);
		CarAnswer.forget(store, 12L);
		assertEquals("a trip without a question changes nothing", 1, store.questions.size());
	}

	@Test
	public void theRunningTripTakesTheCarHeChose()
	{
		FakeStore store = atHome();
		store.runningTripId = 7L;
		CarAnswer.Result result = CarAnswer.apply(store, 7L, BMW);
		assertTrue("it is the running trip", result.running);
		assertEquals("and the pages follow the car", 1, store.selected.size());
	}
}
