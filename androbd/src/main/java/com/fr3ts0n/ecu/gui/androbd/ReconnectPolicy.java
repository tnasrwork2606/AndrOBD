/*
 * Yaris Monitor - automatic reconnect while a trip is open
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Decides when to try the adapter again after the connection dropped.
 * <p>
 * A trip survives a short interruption, so while the trip is still open and the
 * adapter is neither connected nor connecting, the service retries at a fixed
 * interval. It never retries once the trip has closed.
 */
public final class ReconnectPolicy
{
	/** wait between two attempts */
	public static final long RETRY_INTERVAL_MS = 8000L;
	/** attempts before giving up; fifteen attempts cover the two minute grace */
	public static final int MAX_ATTEMPTS = 15;

	private long lastAttemptMs = -1L;
	private int attempts;

	public void reset()
	{
		lastAttemptMs = -1L;
		attempts = 0;
	}

	public int getAttempts()
	{
		return attempts;
	}

	/**
	 * @param tripRecording a trip is still open, including its grace period
	 * @param connected the adapter is connected
	 * @param connecting a connection attempt is already running
	 * @param now current time
	 * @return true when a new attempt should start now
	 */
	public boolean shouldRetry(boolean tripRecording, boolean connected, boolean connecting, long now)
	{
		if (!tripRecording || connected || connecting)
		{
			return false;
		}
		if (attempts >= MAX_ATTEMPTS)
		{
			return false;
		}
		if (lastAttemptMs >= 0L && now - lastAttemptMs < RETRY_INTERVAL_MS)
		{
			return false;
		}
		return true;
	}

	/** remember that an attempt was started */
	public void onAttempt(long now)
	{
		lastAttemptMs = now;
		attempts++;
	}
}
