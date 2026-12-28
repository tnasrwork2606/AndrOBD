/*
 * Yaris Monitor - what one connection remembers about the car
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The state of the car question for one connection and one trip.
 * <p>
 * A new connection starts from nothing, so the answers of the car before it are
 * never used for the car after it. Inside one trip the answer is kept: a short
 * reconnect must not ask again and must not move the trip to another car.
 */
final class CarSession
{
	/** true once the fingerprint of this connection has been taken */
	private boolean taken;
	/** the trip whose car is settled, 0 when none */
	private long answeredTripId;

	/** a new connection, or a new trip, starts with nothing remembered */
	synchronized void reset()
	{
		taken = false;
		answeredTripId = 0L;
	}

	/**
	 * A reset in the middle of a trip: the fingerprint is taken again, but the car
	 * of this trip is still known, so the app does not ask again in the same trip.
	 */
	synchronized void clearTaken()
	{
		taken = false;
	}

	/** @return true when the fingerprint of this connection has been taken */
	synchronized boolean isTaken()
	{
		return taken;
	}

	/** the fingerprint of this connection has been taken */
	synchronized void markTaken()
	{
		taken = true;
	}

	/**
	 * @param tripId the trip which is recording
	 * @return true when this trip's car is settled already
	 */
	synchronized boolean isAnswered(long tripId)
	{
		return tripId > 0L && answeredTripId == tripId;
	}

	/** @param tripId the trip whose car is settled now */
	synchronized void markAnswered(long tripId)
	{
		answeredTripId = tripId;
	}

	/** @return the trip whose car is settled, 0 when none */
	synchronized long answeredTripId()
	{
		return answeredTripId;
	}
}
