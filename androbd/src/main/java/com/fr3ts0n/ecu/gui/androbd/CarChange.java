/*
 * Yaris Monitor - what a new fingerprint means for the running trip
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * What to do with the running trip when a reset shows the car again.
 * <p>
 * A reset in the middle of a trip used to forget which car the trip belonged to,
 * so the app could ask again in the same trip. The answer is kept now, and only
 * a clearly different car ends the trip: one car which matches and is not the
 * trip's car. No match or several is not clear, and the trip keeps its car.
 */
final class CarChange
{
	/** the trip keeps the car it started on */
	static final int KEEP = 0;
	/** the trip has no car yet and one car matched: take it */
	static final int APPLY = 1;
	/** the trip has no car and no single match: ask */
	static final int ASK = 2;
	/** a clearly different car: the trip ends and a new one starts */
	static final int NEW_TRIP = 3;

	private CarChange()
	{
		// static use only
	}

	/**
	 * @param tripCarId the car of the running trip, 0 when it has none
	 * @param asks true when no car or several cars match the fingerprint
	 * @param matchedCarId the single car which matched, 0 when none did
	 * @return one of the constants above
	 */
	static int of(long tripCarId, boolean asks, long matchedCarId)
	{
		if (tripCarId <= 0L)
		{
			// the trip has no car yet: the question, or the single match
			return asks ? ASK : APPLY;
		}
		if (asks || matchedCarId <= 0L)
		{
			// not a clearly different car: the trip keeps the car it started on
			return KEEP;
		}
		return matchedCarId == tripCarId ? KEEP : NEW_TRIP;
	}
}
