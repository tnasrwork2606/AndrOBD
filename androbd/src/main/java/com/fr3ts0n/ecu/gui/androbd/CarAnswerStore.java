/*
 * Yaris Monitor - the store side of answering the car question
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * What answering the car question needs from the database.
 * <p>
 * The answer has to work at home too, without the adapter and without the
 * service: the page's own store does the same work then. One interface, so the
 * service and the page cannot do it differently, and a fake store can test it.
 */
interface CarAnswerStore
{
	/** @return the trip which is recording, 0 when none is */
	long runningTripId();

	/** @return the car of that trip, 0 when it has none */
	long carOfTrip(long tripId);

	/** @return the car questions which are still open */
	CarQuestion openQuestions();

	/** @param questions the car questions which are still open */
	void saveQuestions(CarQuestion questions);

	/** @param tripId the trip to move */
	void moveTripToCar(long tripId, long carId);

	/** @param carId the car which remembers the fingerprint */
	void setCarFingerprint(long carId, String fingerprint);

	/** @param carId the car the pages show */
	void selectCar(long carId);
}
