/*
 * Yaris Monitor - the car the last rate belongs to
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * His G after b14: the stall log said "39.2 answers a second, Yaris" after a trip which was
 * saved under the BMW. The line takes the car of the trip the readings came from, and a trip
 * which has just ended belongs to no running trip any more, so its car is kept here until
 * the next trip has one of its own. Never the car which was only chosen last.
 */
final class TripCarMemo
{
	/** the car of the trip which ran last */
	private long carId;

	/**
	 * @param tripId the running trip, 0 when none runs
	 * @param tripCarId the car of that trip, 0 when it has none yet
	 */
	void running(long tripId, long tripCarId)
	{
		if (tripId > 0L && tripCarId > 0L)
		{
			carId = tripCarId;
		}
	}

	/**
	 * @param tripId the running trip, 0 when none runs
	 * @param tripCarId the car of that trip, 0 when it has none yet
	 * @return the car the readings belong to, 0 when there is none
	 */
	long carOf(long tripId, long tripCarId)
	{
		return tripId > 0L ? tripCarId : carId;
	}
}
