/*
 * Yaris Monitor - when the recording service gives up
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The service must not sit there connected forever. If the engine never starts
 * within five minutes of the adapter connecting, or the connection fails while
 * no trip is open, it releases the adapter and stops.
 */
public final class ServicePolicy
{
	/** how long the service waits for the engine to start */
	public static final long NO_TRIP_TIMEOUT_MS = 5L * 60L * 1000L;

	private ServicePolicy()
	{
		// static use only
	}

	/**
	 * @param connected the adapter is connected
	 * @param recording a trip is open, including its grace period
	 * @param connectedSinceMs time the connection was established, -1 when not connected
	 * @param now current time
	 * @return true when the service should release the adapter and stop
	 */
	public static boolean shouldStop(boolean connected, boolean recording,
	                                 long connectedSinceMs, long now)
	{
		if (recording || !connected || connectedSinceMs <= 0L)
		{
			return false;
		}
		return now - connectedSinceMs >= NO_TRIP_TIMEOUT_MS;
	}

	/**
	 * @param recording a trip is open
	 * @param connecting a connection attempt is running
	 * @return true when a failed connection leaves nothing to do
	 */
	public static boolean shouldStopAfterFailure(boolean recording, boolean connecting)
	{
		return !recording && !connecting;
	}
}
