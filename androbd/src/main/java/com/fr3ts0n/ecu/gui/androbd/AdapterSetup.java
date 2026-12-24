/*
 * Yaris Monitor - one owner for every adapter reset
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The one place which decides when the adapter is set up again, and which
 * remembers when that last happened.
 * <p>
 * Two rules ask for it: the watchdog, when the live answers did not come back,
 * and the setup rule, when the setup is stuck. They used to keep their own time,
 * so a restart by the watchdog at one second was followed by a restart by the
 * setup rule at the next, and the attempt after that waited a whole minute.
 * Both now go through here, and no two restarts are closer than the gap.
 */
final class AdapterSetup
{
	/** two restarts are never closer together than this */
	static final long MIN_GAP_MS = 20000L;

	/** when the adapter was last set up again, 0 when never on this connection */
	private long lastRestartMs;

	/** when the connection opened, which the silence is counted from */
	private long connectedSinceMs;

	/** a new connection starts with a clean count */
	void reset()
	{
		lastRestartMs = 0L;
		connectedSinceMs = 0L;
	}

	/** @param now when the connection opened */
	void onConnected(long now)
	{
		connectedSinceMs = now;
	}

	long connectedSinceMs()
	{
		return connectedSinceMs;
	}

	long lastRestartMs()
	{
		return lastRestartMs;
	}

	/**
	 * @param now the moment to look at
	 * @param linkUp the adapter is connected
	 * @param adapterReady the setup finished and the ECU was found
	 * @param watchdogAsked the watchdog says the live answers did not come back
	 * @param setupStuck the setup rule says the setup cannot finish by itself
	 * @return true when the adapter should be set up again now
	 */
	boolean shouldRestart(long now, boolean linkUp, boolean adapterReady,
	                      boolean watchdogAsked, boolean setupStuck)
	{
		if (!linkUp || adapterReady)
		{
			return false;
		}
		if (!watchdogAsked && !setupStuck)
		{
			return false;
		}
		return lastRestartMs <= 0L || now - lastRestartMs >= MIN_GAP_MS;
	}

	/**
	 * Remember the restart, which is also the moment the next silence is counted
	 * from: the adapter is being set up again now, not from the old connection.
	 *
	 * @param now the moment of the restart
	 */
	void onRestart(long now)
	{
		lastRestartMs = now;
		connectedSinceMs = now;
	}
}
