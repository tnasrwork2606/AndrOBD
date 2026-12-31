/*
 * Yaris Monitor - the car the trips which start from now belong to
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * His point 3 after b14: after a trip in the BMW the next trip started in the Honda under the
 * BMW again, because the recorder's car was set once and never set back. The car of the trips
 * which start from now is 0 - not known - on every new connection, and it becomes a car only
 * when this connection recognises one or he answers the question. The recorder keeps the same
 * object across connections, so this state has to be cleared by the connection, not by the
 * object being new.
 */
final class TripCarState
{
	/** the car of the trips which start from now, 0 while it is not known */
	private long carId;

	/** a new connection: the car of the connection before is not this one's */
	void onConnection()
	{
		carId = 0L;
	}

	/**
	 * @param id the car this connection recognised, or the one he chose
	 */
	void recognised(long id)
	{
		carId = id > 0L ? id : 0L;
	}

	/** @return the car of the trips which start from now, 0 while it is not known */
	long current()
	{
		return carId;
	}
}
