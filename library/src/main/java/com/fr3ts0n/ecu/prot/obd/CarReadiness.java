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

	/** this many different PIDs refused in a row mean the car is not ready */
	public static final int REFUSALS_IN_A_ROW = 3;

	private volatile boolean ready = true;

	/** the PIDs refused since the last good answer */
	private final Set<Integer> refusedInARow = new HashSet<Integer>();

	/** @return true when the car answers, false while it is not ready */
	public boolean isReady()
	{
		return ready;
	}

	/**
	 * @param now the moment
	 * @return true when the state changed to not ready now
	 */
	public synchronized boolean onMaskRefused(long now)
	{
		refusedInARow.clear();
		boolean changed = ready;
		ready = false;
		return changed;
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
		ready = false;
		return true;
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
		return changed;
	}

	/** a new connection starts ready, as the car may well be running */
	public synchronized void reset()
	{
		refusedInARow.clear();
		ready = true;
	}
}
