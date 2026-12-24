/*
 * Yaris Monitor - adapter setup which never finishes
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * What to do when the adapter setup does not finish at all.
 * <p>
 * A setup command can be lost together with its prompt. The protocol asks it
 * again a bounded number of times, but an adapter which answers nothing at all
 * would sit there: no text arrives, so nothing can move the queue on, and the
 * connection ends with no live data. Thirty seconds after the connection, with
 * no text from the adapter since it, the adapter is set up again from the start,
 * and not more often than every twenty seconds.
 */
final class SetupRestart
{
	/** a connection which has not finished its setup after this long is started again */
	public static final long GIVE_UP_MS = 30_000L;

	/** two restarts are never closer together than this */
	public static final long MIN_GAP_MS = 20_000L;

	/** when the adapter was last set up again, 0 when never on this connection */
	private long lastRestartMs;

	/** a new connection starts with a clean count */
	void reset()
	{
		lastRestartMs = 0L;
	}

	/** @return when the adapter was last set up again, 0 when never */
	long lastRestartMs()
	{
		return lastRestartMs;
	}

	/**
	 * @param linkUp the adapter is connected
	 * @param adapterReady the setup finished and the ECU was found
	 * @param connectedSinceMs when the connection opened, 0 when it is not open
	 * @param lastTextMs when the adapter last sent anything, 0 when never
	 * @param now the moment to measure from
	 * @return true when the adapter should be set up again now
	 */
	boolean shouldRestart(boolean linkUp, boolean adapterReady, long connectedSinceMs,
	                      long lastTextMs, long now)
	{
		if (!linkUp || adapterReady || connectedSinceMs <= 0L)
		{
			return false;
		}
		// the silence is counted from the later of the two: the connection opening
		// and the last text from the adapter. Text which keeps arriving means the
		// protocol can still move on by itself, and a restart would only cut a slow
		// setup short; text which stopped thirty seconds ago means it cannot.
		long from = Math.max(connectedSinceMs, lastTextMs);
		if (now - from < GIVE_UP_MS)
		{
			return false;
		}
		return lastRestartMs <= 0L || now - lastRestartMs >= MIN_GAP_MS;
	}

	/**
	 * A setup command which used all its retries cannot be answered any more, so
	 * waiting for the silence would only delay the restart: it happens at once,
	 * with the same twenty second gap between two of them.
	 *
	 * @param linkUp the adapter is connected
	 * @param adapterReady the setup finished and the ECU was found
	 * @param commandGaveUp a setup command used all its retries
	 * @param now the moment to measure from
	 * @return true when the adapter should be set up again now
	 */
	boolean shouldRestartAtOnce(boolean linkUp, boolean adapterReady, boolean commandGaveUp,
	                            long now)
	{
		if (!linkUp || adapterReady || !commandGaveUp)
		{
			return false;
		}
		return lastRestartMs <= 0L || now - lastRestartMs >= MIN_GAP_MS;
	}

	/** remember that the adapter is being set up again */
	void onRestart(long now)
	{
		lastRestartMs = now;
	}
}
