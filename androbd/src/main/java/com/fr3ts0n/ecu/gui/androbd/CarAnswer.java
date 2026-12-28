/*
 * Yaris Monitor - the answer to the car question
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * One way of applying the answer to "which car is this?", with the service and
 * without it.
 * <p>
 * His review: the answer worked only while the service was running, so an answer
 * given at home did nothing - the dialog closed, the trip did not move and the
 * question came back every time. The work itself is here now, on the store, so the
 * service and the page do exactly the same thing.
 */
final class CarAnswer
{
	/** what the answer did */
	static final class Result
	{
		/** the trip was moved and the question is gone */
		boolean moved;
		/** the answered trip is the trip which is recording */
		boolean running;
		/** another question is still open */
		boolean more;
	}

	private CarAnswer()
	{
		// static use only
	}

	/**
	 * A trip which was moved by hand or deleted has no open question any more.
	 *
	 * @param store the store
	 * @param tripId the trip which moved or went away
	 */
	static void forget(CarAnswerStore store, long tripId)
	{
		if (store == null || tripId <= 0L)
		{
			return;
		}
		CarQuestion open = store.openQuestions();
		if (open.remove(tripId))
		{
			store.saveQuestions(open);
		}
	}

	/**
	 * Move the trip the question was asked for to the car he chose, remember the
	 * fingerprint on that car, and remove the question.
	 *
	 * @param store the store of the service or of the page
	 * @param tripId the trip the question was asked for
	 * @param carId the car he chose
	 * @return what happened
	 */
	static Result apply(CarAnswerStore store, long tripId, long carId)
	{
		Result result = new Result();
		if (store == null || tripId <= 0L || carId <= 0L)
		{
			return result;
		}
		CarQuestion open = store.openQuestions();
		CarQuestion.Entry entry = open.of(tripId);
		String fingerprint = entry == null ? "" : entry.fingerprint;
		store.moveTripToCar(tripId, carId);
		if (fingerprint.length() > 0)
		{
			store.setCarFingerprint(carId, fingerprint);
		}
		open.remove(tripId);
		store.saveQuestions(open);
		result.moved = true;
		result.running = tripId == store.runningTripId();
		result.more = !open.isEmpty();
		if (result.running || store.runningTripId() <= 0L)
		{
			// the trip which is running, or nothing at all: the pages follow the car
			// he chose. An older trip must not take the car of the trip of now.
			store.selectCar(carId);
		}
		return result;
	}
}
