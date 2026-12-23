/*
 * Yaris Monitor - which OBD service the trip recorder needs
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The trip recorder needs live data (service 01) from the adapter, and it needs
 * it whether or not a screen is open.
 * <p>
 * Upstream starts live data from the screen when it hears that the ECU has been
 * detected, so a recording that runs with the screen closed never gets any
 * readings. These two decisions let the service do it itself.
 * <p>
 * Reading fault codes or another service is a pause, not the end of a trip: when
 * that service finishes the protocol falls back to "no service", and live data
 * has to come back by itself.
 */
public final class LiveDataPolicy
{
	/** ObdProt.OBD_SVC_NONE */
	public static final int SERVICE_NONE = 0x00;
	/** ObdProt.OBD_SVC_DATA */
	public static final int SERVICE_DATA = 0x01;
	/** a backup limit: another service never holds live data back longer than this */
	public static final long OTHER_SERVICE_LIMIT_MS = 60_000L;

	private LiveDataPolicy()
	{
		// static use only
	}

	/**
	 * @param connected the adapter answers
	 * @param ecuDetected the protocol has found the ECU
	 * @param currentService the service the protocol is running now
	 * @return true when live data should be started
	 */
	public static boolean shouldStartLiveData(boolean connected, boolean ecuDetected,
	                                          int currentService)
	{
		return connected && ecuDetected && currentService == SERVICE_NONE;
	}

	/**
	 * Live data comes back after another service, such as fault codes, has
	 * finished, so a running trip keeps its readings.
	 *
	 * @param connected the adapter answers
	 * @param tripRecording a trip is open
	 * @param currentService the service the protocol is running now
	 * @return true when live data should be resumed
	 */
	public static boolean shouldReturnToLiveData(boolean connected, boolean tripRecording,
	                                             int currentService)
	{
		return connected && tripRecording && currentService == SERVICE_NONE;
	}

	/**
	 * @param currentService the service the protocol is running now
	 * @return true when a different service is interrupting the readings
	 */
	public static boolean isPausedByAnotherService(int currentService)
	{
		return currentService != SERVICE_DATA;
	}

	/**
	 * @param currentService the service the protocol is running now
	 * @return true when another service, not live data and not "none", is running
	 */
	public static boolean isOtherServiceRunning(int currentService)
	{
		return currentService != SERVICE_DATA && currentService != SERVICE_NONE;
	}

	/**
	 * Another service keeps its number after it has finished, so the number alone
	 * cannot say whether it is still reading. It is finished when the protocol has
	 * nothing left to send, or when it has been running longer than the limit.
	 *
	 * @param currentService the service the protocol is running now
	 * @param libraryBusy the protocol still has requests queued
	 * @param sinceMs when that service started, negative when it is not running
	 * @param now current time
	 * @return true when the other service has finished and live data may come back
	 */
	public static boolean isOtherServiceFinished(int currentService, boolean libraryBusy,
	                                             long sinceMs, long now)
	{
		if (!isOtherServiceRunning(currentService) || sinceMs < 0L)
		{
			return false;
		}
		return !libraryBusy || now - sinceMs >= OTHER_SERVICE_LIMIT_MS;
	}
}
