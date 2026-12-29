/*
 * Yaris Monitor - which readings are saved, his point 9
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.HashMap;
import java.util.Map;

/**
 * His point 9: saving fewer rows. The windows are added to the normal saving, not
 * instead of it.
 * <ul>
 *   <li>A K-line car saves every reading, as b13 did.</li>
 *   <li>A CAN car saves each PID at most twice a second during the whole trip.</li>
 *   <li>A CAN car saves every reading from 60 seconds before to 60 seconds after a
 *       mark, or after the first moment a fault is seen in the trip.</li>
 *   <li>The gauges and the trip totals still use every answer; this decides only
 *       what is written down.</li>
 *   <li>PIDs 11 and 47 are saved together, so the throttle comparison never loses
 *       one half of a pair.</li>
 * </ul>
 */
final class SaveThrottle
{
	/** the shortest gap between two saved readings of one PID on a CAN car */
	static final long CAN_GAP_MS = 500L;
	/** how far a mark or a fault keeps every reading */
	static final long WINDOW_MS = 60_000L;

	/** the throttle pedal and its pair, saved together */
	static final int PID_THROTTLE = 0x11;
	static final int PID_THROTTLE_2 = 0x47;

	/** when each PID was last saved */
	private final Map<Integer, Long> lastSaved = new HashMap<Integer, Long>();

	/** the moments a mark or a fault was seen, as [from, to] pairs */
	private final java.util.List<long[]> windows = new java.util.ArrayList<long[]>();

	/** true once the first fault of a trip has opened its window */
	private boolean faultWindowOpened;

	/**
	 * His review of 1383992a, point 3b: a new trip starts with no window of the trip
	 * before it. Without this the fault window of the first trip stayed open for ever,
	 * so only that trip kept its readings around a fault and every later trip lost
	 * them.
	 */
	void reset()
	{
		lastSaved.clear();
		windows.clear();
		faultWindowOpened = false;
	}

	/**
	 * His rule for a fault: only around the first moment it is seen in a trip, so a
	 * fault which stays set does not keep the whole trip.
	 *
	 * @param momentMs the first moment the fault was seen
	 * @return true when this call opened the window
	 */
	boolean openFaultWindow(long momentMs)
	{
		if (faultWindowOpened)
		{
			return false;
		}
		faultWindowOpened = true;
		openWindow(momentMs);
		return true;
	}

	/**
	 * @param momentMs the time a mark was set or a fault was first seen
	 */
	void openWindow(long momentMs)
	{
		long[] window = {momentMs - WINDOW_MS, momentMs + WINDOW_MS};
		// overlapping windows are merged: nothing is saved twice and the order stays
		for (long[] one : windows)
		{
			if (window[0] <= one[1] && one[0] <= window[1])
			{
				one[0] = Math.min(one[0], window[0]);
				one[1] = Math.max(one[1], window[1]);
				return;
			}
		}
		windows.add(window);
	}

	/** @return true when that moment is inside a mark or a fault window */
	boolean inWindow(long momentMs)
	{
		for (long[] one : windows)
		{
			if (momentMs >= one[0] && momentMs <= one[1])
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * @param canCar true when the adapter reported a CAN protocol
	 * @param pid the PID of the reading
	 * @param momentMs when the reading was made
	 * @return true when this reading is written down
	 */
	boolean shouldSave(boolean canCar, int pid, long momentMs)
	{
		if (!canCar)
		{
			// every K-line reading is saved, as b13 did
			return true;
		}
		if (inWindow(momentMs))
		{
			// around a mark or a fault everything is kept
			return true;
		}
		Long last = lastSaved.get(Integer.valueOf(pid));
		if (last != null && last.longValue() == momentMs)
		{
			// the other half of the throttle pair, saved at this same moment
			return true;
		}
		if (last != null && momentMs - last.longValue() < CAN_GAP_MS)
		{
			return false;
		}
		noteSaved(pid, momentMs);
		return true;
	}

	/**
	 * Records that this reading was saved, and keeps its pair with it.
	 *
	 * @param pid the PID
	 * @param momentMs when it was saved
	 */
	private void noteSaved(int pid, long momentMs)
	{
		lastSaved.put(Integer.valueOf(pid), Long.valueOf(momentMs));
		if (pid == PID_THROTTLE)
		{
			// the pair is saved with it, so a comparison never has one half only
			lastSaved.put(Integer.valueOf(PID_THROTTLE_2), Long.valueOf(momentMs));
		}
		else if (pid == PID_THROTTLE_2)
		{
			lastSaved.put(Integer.valueOf(PID_THROTTLE), Long.valueOf(momentMs));
		}
	}
}
