/*
 * Yaris Monitor - polling planner
 *
 * This file is part of a fork of AndrOBD and is distributed under the
 * same licence (GPL-2.0-or-later), keeping the original author credits.
 *
 * Original project: (C) Copyright 2015 by fr3ts0n <erwin.scheuch-heilig@gmx.at>
 */

package com.fr3ts0n.ecu.prot.obd;

import com.fr3ts0n.ecu.ObdPid;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * Chooses the next PID to request.
 * <p>
 * Three poll groups (fast, medium, slow) get their own minimum period, and the
 * two throttle sensors (TP and TP_B) are kept adjacent so a pair of readings
 * describes the same moment as closely as the adapter allows.
 * <p>
 * A PID is picked by the largest overdue time, so fast readings are requested
 * continuously while the medium and slow groups still get their turn on a slow
 * protocol. Nothing here depends on Android.
 */
public final class PollPlanner
{
	/** poll group identifiers */
	public static final int GROUP_FAST = 0;
	public static final int GROUP_MEDIUM = 1;
	public static final int GROUP_SLOW = 2;
	public static final int GROUP_OTHER = 3;

	/** throttle position A */
	public static final int PID_TP = 0x11;
	/** throttle position B */
	public static final int PID_TP_B = 0x47;

	private static final int[] FAST_PIDS = {0x0C, 0x0D, 0x10, PID_TP, PID_TP_B};
	private static final int[] MEDIUM_PIDS = {0x4C, 0x49, 0x4A};
	private static final int[] SLOW_PIDS = {0x04, 0x05, 0x06, 0x07, 0x0E, 0x0F,
			0x14, 0x15, 0x42, 0x44, 0x45};

	/** minimum time between two requests of the same PID, per group */
	private static volatile long fastPeriodMs = 0L;
	private static volatile long mediumPeriodMs = 1000L;
	private static volatile long slowPeriodMs = 5000L;

	private static volatile boolean pairEnabled = true;
	/**
	 * off until the trip recorder asks for it: the original round robin order is
	 * what everything else in the app expects, and the planner changes the order
	 * of the very first request.
	 */
	private static volatile boolean enabled = false;

	private static final Map<Integer, Long> lastRequest = new HashMap<Integer, Long>();
	private static boolean pairPending = false;
	private static boolean wrapped = false;

	private PollPlanner()
	{
		// static use only
	}

	/** forget everything learned so far */
	public static synchronized void reset()
	{
		lastRequest.clear();
		pairPending = false;
		wrapped = false;
	}

	/** switch planning on or off; off restores the original round robin */
	public static synchronized void setEnabled(boolean on)
	{
		enabled = on;
		if (!on)
		{
			reset();
		}
	}

	public static boolean isEnabled()
	{
		return enabled;
	}

	/**
	 * set the minimum period of each group
	 *
	 * @param fastMs   period of the fast group in ms
	 * @param mediumMs period of the medium group in ms
	 * @param slowMs   period of the slow group in ms
	 */
	public static void setGroupPeriods(long fastMs, long mediumMs, long slowMs)
	{
		fastPeriodMs = Math.max(0L, fastMs);
		mediumPeriodMs = Math.max(0L, mediumMs);
		slowPeriodMs = Math.max(0L, slowMs);
	}

	/** enable or disable keeping TP and TP_B adjacent */
	public static void setPairEnabled(boolean on)
	{
		pairEnabled = on;
	}

	public static long getFastPeriodMs()
	{
		return fastPeriodMs;
	}

	public static long getMediumPeriodMs()
	{
		return mediumPeriodMs;
	}

	public static long getSlowPeriodMs()
	{
		return slowPeriodMs;
	}

	/** true when every supported PID has been requested at least once */
	public static boolean wasWrapped()
	{
		return wrapped;
	}

	/** poll group of a PID */
	public static int groupOf(int pid)
	{
		if (contains(FAST_PIDS, pid))
		{
			return GROUP_FAST;
		}
		if (contains(MEDIUM_PIDS, pid))
		{
			return GROUP_MEDIUM;
		}
		if (contains(SLOW_PIDS, pid))
		{
			return GROUP_SLOW;
		}
		return GROUP_OTHER;
	}

	/** minimum period of the group a PID belongs to */
	public static long periodOf(int pid)
	{
		switch (groupOf(pid))
		{
			case GROUP_FAST:
				return fastPeriodMs;
			case GROUP_MEDIUM:
				return mediumPeriodMs;
			default:
				return slowPeriodMs;
		}
	}

	/**
	 * choose the next PID to request
	 *
	 * @param supported list of supported PIDs
	 * @param now       current time in ms
	 * @return the PID to request, or null if the planner is off or the list is empty
	 */
	public static synchronized Integer choose(Collection<ObdPid> supported, long now)
	{
		if (!enabled || supported == null || supported.isEmpty())
		{
			return null;
		}

		// the second throttle sensor is requested right after the first one
		if (pairPending)
		{
			pairPending = false;
			if (pairEnabled && hasPid(supported, PID_TP_B))
			{
				lastRequest.put(Integer.valueOf(PID_TP_B), Long.valueOf(now));
				return Integer.valueOf(PID_TP_B);
			}
		}

		Integer chosen = null;
		long chosenOverdue = Long.MIN_VALUE;
		int chosenGroup = Integer.MAX_VALUE;

		for (ObdPid obdPid : supported)
		{
			int code = obdPid.intValue();
			Integer key = Integer.valueOf(code);
			Long last = lastRequest.get(key);
			long overdue;

			if (last == null)
			{
				// never requested: due immediately, highest group first
				overdue = Long.MAX_VALUE - periodOf(code);
			}
			else
			{
				overdue = now - last.longValue() - periodOf(code);
			}

			int group = groupOf(code);
			if (chosen == null || overdue > chosenOverdue
					|| (overdue == chosenOverdue && group < chosenGroup))
			{
				chosen = key;
				chosenOverdue = overdue;
				chosenGroup = group;
			}
		}

		if (chosen == null)
		{
			return null;
		}

		lastRequest.put(chosen, Long.valueOf(now));
		wrapped = allRequested(supported);

		if (pairEnabled && chosen.intValue() == PID_TP && hasPid(supported, PID_TP_B))
		{
			pairPending = true;
		}
		return chosen;
	}

	private static boolean allRequested(Collection<ObdPid> supported)
	{
		for (ObdPid obdPid : supported)
		{
			if (!lastRequest.containsKey(Integer.valueOf(obdPid.intValue())))
			{
				return false;
			}
		}
		return true;
	}

	private static boolean hasPid(Collection<ObdPid> supported, int pid)
	{
		for (ObdPid obdPid : supported)
		{
			if (obdPid.intValue() == pid)
			{
				return true;
			}
		}
		return false;
	}

	private static boolean contains(int[] values, int value)
	{
		for (int current : values)
		{
			if (current == value)
			{
				return true;
			}
		}
		return false;
	}
}
