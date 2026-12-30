/*
 * Yaris Monitor - the car is not ready before the engine starts
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import java.util.HashSet;
import java.util.Set;

/**
 * His point 1 after b14: the app was connected before the engine started, the car
 * refused every request with NRC 0x22, the protocol switched the service off, the
 * supervisor started live data again and the car refused again - a dialog again and
 * again, and the trip's first ninety seconds full of gaps.
 * <p>
 * The car is not ready when the supported-PID request is refused, or when three
 * different PIDs in a row are refused with no good answer between them. Then only
 * 0100 is asked, once every two seconds, until the car answers something good again.
 */
public final class CarReadiness
{
	/** while the car is not ready, only the supported-PID request goes out, this often */
	public static final long ASK_MS = 2000L;

	/** his battery rule: that pace holds for the first two minutes of the waiting */
	public static final long FAST_WAIT_MS = 120_000L;

	/** after the first two minutes the car is asked this often, so a forgotten phone
	 *  does not keep it awake */
	public static final long SLOW_ASK_MS = 10_000L;

	/** after ten minutes of no good answer the app stops asking and lets the car sleep */
	public static final long GIVE_UP_MS = 600_000L;

	/** this many different PIDs refused in a row mean the car is not ready */
	public static final int REFUSALS_IN_A_ROW = 3;

	private volatile boolean ready = true;

	/** the PIDs refused since the last good answer */
	private final Set<Integer> refusedInARow = new HashSet<Integer>();

	/** the car refused a request: it is awake and says no */
	public static final int CAUSE_REFUSED = 1;
	/** the car said nothing at all: a sleeping car, a lost link, an adapter which
	 *  cannot connect */
	public static final int CAUSE_SILENT = 2;

	/** why the waiting began, 0 while the car is ready */
	private volatile int cause;

	/** when the waiting began, 0 while the car is ready */
	private volatile long waitingSinceMs;

	/** when the car last gave a good answer in this connection, 0 when it never did */
	private volatile long lastGoodAnswerMs;

	/** @return why the car is not ready, or 0 while it is */
	public int cause()
	{
		return ready ? 0 : cause;
	}

	/** @return true when the car refused a request */
	public boolean isRefused()
	{
		return !ready && cause == CAUSE_REFUSED;
	}

	/** @return true when the car said nothing at all */
	public boolean isSilent()
	{
		return !ready && cause == CAUSE_SILENT;
	}

	/** @return when the car last answered well in this connection, 0 when never */
	public long lastGoodAnswerMs()
	{
		return lastGoodAnswerMs;
	}

	/** @return true when the car answered well at least once in this connection */
	public boolean hasHadGoodAnswer()
	{
		return lastGoodAnswerMs > 0L;
	}

	/** @return true when the car answers, false while it is not ready */
	public boolean isReady()
	{
		return ready;
	}

	/** @return when the waiting for the car began, 0 while it answers */
	public long waitingSinceMs()
	{
		return ready ? 0L : waitingSinceMs;
	}

	/**
	 * His battery rule: a car which is not ready is asked every two seconds for the
	 * first two minutes, and every ten seconds after that.
	 *
	 * @param now the moment
	 * @return how long to wait before the next supported-PID request
	 */
	public long askIntervalMs(long now)
	{
		long since = waitingSinceMs();
		if (isRefused() && (since <= 0L || now - since < FAST_WAIT_MS))
		{
			// his case 2: a car which refuses is asked every two seconds first
			return ASK_MS;
		}
		return SLOW_ASK_MS;
	}

	/**
	 * His case 1 and 3: a car which says nothing keeps b13's recovery for the first two
	 * minutes, so a real stall while driving comes back as fast as it did in b13.
	 *
	 * @param now the moment
	 * @return true while the old recovery may run unchanged
	 */
	public boolean recoveryAsInB13(long now)
	{
		long since = waitingSinceMs();
		return isSilent() && since > 0L && now - since < FAST_WAIT_MS;
	}

	/**
	 * @param now the moment
	 * @return true when ten minutes passed with no good answer, so the app stops
	 */
	public boolean hasGivenUp(long now)
	{
		long since = waitingSinceMs();
		return since > 0L && now - since >= GIVE_UP_MS;
	}

	/**
	 * The car gave no answer at all, which is what a car with its ignition off does
	 * (and an adapter which answers UNABLE TO CONNECT). The waiting is the same as
	 * after a refusal: it is the car not answering, not the way it says so.
	 *
	 * @param now the moment
	 * @return true when the waiting began now
	 */
	public synchronized boolean onNoAnswer(long now)
	{
		refusedInARow.clear();
		return beginWaiting(CAUSE_SILENT, now);
	}

	/**
	 * @param now the moment
	 * @return true when the state changed to not ready now
	 */
	public synchronized boolean onMaskRefused(long now)
	{
		refusedInARow.clear();
		return beginWaiting(CAUSE_REFUSED, now);
	}

	/**
	 * His rule of the state, not of the clock: a waiting which is already running does
	 * not start again, so a link which comes back without a good answer keeps the same
	 * ten minutes.
	 *
	 * @param why the cause of the waiting
	 * @param now the moment
	 * @return true when the waiting began now
	 */
	private boolean beginWaiting(int why, long now)
	{
		if (!ready)
		{
			return false;
		}
		ready = false;
		cause = why;
		waitingSinceMs = now;
		return true;
	}

	/**
	 * @param pid the PID the car refused
	 * @param now the moment
	 * @return true when the state changed to not ready now
	 */
	public synchronized boolean onPidRefused(int pid, long now)
	{
		if (!ready)
		{
			return false;
		}
		refusedInARow.add(Integer.valueOf(pid));
		if (refusedInARow.size() < REFUSALS_IN_A_ROW)
		{
			return false;
		}
		refusedInARow.clear();
		return beginWaiting(CAUSE_REFUSED, now);
	}

	/**
	 * @param now the moment
	 * @return true when the state changed to ready now
	 */
	public synchronized boolean onGoodAnswer(long now)
	{
		refusedInARow.clear();
		boolean changed = !ready;
		ready = true;
		cause = 0;
		// his rule: one good answer sets the ten minutes back to zero
		waitingSinceMs = 0L;
		lastGoodAnswerMs = now;
		return changed;
	}

	/** a new connection starts ready, as the car may well be running */
	public synchronized void reset()
	{
		refusedInARow.clear();
		ready = true;
		cause = 0;
		waitingSinceMs = 0L;
		lastGoodAnswerMs = 0L;
	}
}
