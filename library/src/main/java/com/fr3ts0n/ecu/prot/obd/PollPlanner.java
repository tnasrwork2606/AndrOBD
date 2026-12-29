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
	/**
	 * PID 01 is the lamp and the number of stored codes. It is read in the slow
	 * group, so watching for a fault moment never takes a turn away from the
	 * fast readings: the engine speed, the speed, the air flow and both throttle
	 * sensors keep their rate whatever PID 01 does.
	 */
	public static final int PID_LAMP = 0x01;

	private static final int[] SLOW_PIDS = {PID_LAMP, 0x04, 0x05, 0x06, 0x07, 0x0E, 0x0F,
			0x14, 0x15, 0x42, 0x44, 0x45};

	/**
	 * The three slow readings the cockpit shows all the time: engine load,
	 * coolant and module voltage. They are never left longer than this between
	 * two requests, even in slow mode, so a page showing them cannot fall back
	 * to "--" while the adapter is answering.
	 */
	public static final long KEEP_MS = 10000L;

	/** slow readings that are always kept at most KEEP_MS apart */
	/**
	 * The lamp and the code count are kept too: in slow mode the slow group is
	 * thirty seconds, and a fault mark that arrives half a minute late is not the
	 * moment he wants to go back to. Ten seconds is the same limit the readings
	 * the cockpit always shows are held to.
	 */
	private static final int[] KEEP_PIDS = {PID_LAMP, 0x04, 0x05, 0x42};

	/** the period those readings are held to, settable so a test can compare */
	private static volatile long keepPeriodMs = KEEP_MS;

	/** the mark of a reading that has waited long enough to be served first */
	private static final long URGENT = Long.MAX_VALUE / 4;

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

	/**
	 * A fast reading that has waited this long is served before anything else,
	 * so speed, rpm, air flow and both throttle sensors are never more than
	 * three seconds old at any answer rate the adapter can hold.
	 */
	public static final long FAST_URGENT_MS = 2500L;

	private static final Map<Integer, Long> lastRequest = new HashMap<Integer, Long>();

	/**
	 * How many fast readings have been picked in a row. On a car without the
	 * throttle pair the slow groups would otherwise take half the line at the four
	 * answers a second an ELM link really gives, so a slow reading is only served
	 * after three fast ones: three of every four requests are fast.
	 */
	private static int fastRun;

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
		fastRun = 0;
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

	/**
	 * @param pid a PID
	 * @return true when it belongs to the fast group on this car
	 */
	private static boolean isFast(int pid)
	{
		if (pid == PID_TP_B)
		{
			// the second throttle sensor belongs to the Yaris: on another car its two
			// readings mean nothing together, so it must not take a fast turn away from
			// the readings which do
			return pairEnabled;
		}
		return contains(FAST_PIDS, pid);
	}

	/** poll group of a PID */
	public static int groupOf(int pid)
	{
		if (isFast(pid))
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

	/**
	 * minimum period of a PID: the period of its group, except that the three
	 * readings the cockpit always shows are never further apart than KEEP_MS
	 */
	public static long periodOf(int pid)
	{
		long period;
		switch (groupOf(pid))
		{
			case GROUP_FAST:
				period = fastPeriodMs;
				break;
			case GROUP_MEDIUM:
				period = mediumPeriodMs;
				break;
			default:
				period = slowPeriodMs;
				break;
		}
		if (isKept(pid))
		{
			period = Math.min(period, keepPeriodMs);
		}
		return period;
	}

	/**
	 * Change the period the always shown slow readings are held to.
	 *
	 * @param ms the period in milliseconds, never less than one second
	 */
	public static void setKeepPeriodMs(long ms)
	{
		keepPeriodMs = Math.max(1000L, ms);
	}

	/** @return the period the always shown slow readings are held to */
	public static long getKeepPeriodMs()
	{
		return keepPeriodMs;
	}

	/**
	 * @param pid a PID code
	 * @return true when this reading is kept at most keepPeriodMs apart
	 */
	public static boolean isKept(int pid)
	{
		for (int kept : KEEP_PIDS)
		{
			if (kept == pid)
			{
				return true;
			}
		}
		return false;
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
				notePick(PID_TP_B);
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

			int group = groupOf(code);
			long period = periodOf(code);
			long age = (last == null) ? Long.MAX_VALUE / 4 : now - last.longValue();
			if (last == null)
			{
				// never requested: due immediately, highest group first
				overdue = Long.MAX_VALUE - period;
			}
			else
			{
				overdue = now - last.longValue() - period;
			}
			// a fast reading that has waited long enough is served before
			// anything else, so it can never reach its three second limit; the
			// rescue is ordered by how far past that point it is, so a slow
			// reading that is merely old never jumps ahead of it
			long rescue = Long.MAX_VALUE;
			if (group == GROUP_FAST)
			{
				rescue = FAST_URGENT_MS;
			}
			else if (isKept(code))
			{
				rescue = keepPeriodMs - 1000L;
			}
			if (last != null && age >= rescue)
			{
				overdue = URGENT + (age - rescue);
			}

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

		/* His point 7: on a CAN car the medium readings - 49, 4A and 4C - were
		   seven seconds old, because the fast group took three of every four turns
		   and the slow group took the fourth. The medium group is exempt from that
		   rule now: when one of them is due it is served, and the fast readings keep
		   their own rate because they are still served first whenever they are due. */
		/* His review of 1383992a, point 4: on a car without the throttle pair the medium
		   readings were almost never chosen. A slow reading which is merely old is more
		   overdue than a medium one which is due, so the medium exemption came too late
		   and 49, 4A and 4C reached 4.1 s, at worst 8.1 s, at his 45 PIDs and 19.2
		   answers a second. When a fast reading has gone out since the last other one
		   and a medium reading is past its period, the most overdue medium goes now, and
		   the run of fast readings is not reset, so the fast four keep their own rate. */
		boolean mediumByHisRule = false;
		if (!pairEnabled && fastRun >= 1)
		{
			Integer mediumPick = mostOverdueMedium(supported, now);
			if (mediumPick != null)
			{
				chosen = mediumPick;
				mediumByHisRule = true;
			}
		}

		boolean medium = groupOf(chosen.intValue()) == GROUP_MEDIUM;
		if (!pairEnabled && !isFast(chosen.intValue()) && !medium && fastRun < 3)
		{
			// three of every four requests must be fast ones on the cars without the
			// throttle pair: take the oldest fast reading instead of this one
			Integer fastPick = oldestFast(supported, now);
			if (fastPick != null)
			{
				chosen = fastPick;
			}
		}
		lastRequest.put(chosen, Long.valueOf(now));
		if (!mediumByHisRule)
		{
			// his point 4: a medium taken by that rule does not end the run of fast ones
			notePick(chosen.intValue());
		}
		wrapped = allRequested(supported);

		if (pairEnabled && chosen.intValue() == PID_TP && hasPid(supported, PID_TP_B))
		{
			pairPending = true;
		}
		return chosen;
	}

	/** @param pid the reading which was just picked */
	private static void notePick(int pid)
	{
		fastRun = isFast(pid) ? fastRun + 1 : 0;
	}

	/**
	 * His review of 1383992a, point 4: the medium reading which is past its period and
	 * has waited longest.
	 *
	 * @param supported the readings the car supports
	 * @param now the moment
	 * @return that reading, or null when no medium reading is past its period
	 */
	private static Integer mostOverdueMedium(Collection<ObdPid> supported, long now)
	{
		Integer best = null;
		long bestOverdue = 0L;
		for (ObdPid obdPid : supported)
		{
			int code = obdPid.intValue();
			if (groupOf(code) != GROUP_MEDIUM)
			{
				continue;
			}
			Long last = lastRequest.get(Integer.valueOf(code));
			long period = periodOf(code);
			long overdue = (last == null)
				? Long.MAX_VALUE / 4 : now - last.longValue() - period;
			if (overdue > bestOverdue)
			{
				bestOverdue = overdue;
				best = Integer.valueOf(code);
			}
		}
		return best;
	}

	/**
	 * @param supported the readings the car supports
	 * @param now the moment
	 * @return the fast reading which has waited longest, or null when there is none
	 */
	private static Integer oldestFast(Collection<ObdPid> supported, long now)
	{
		Integer oldest = null;
		long oldestAge = Long.MIN_VALUE;
		for (ObdPid obdPid : supported)
		{
			int code = obdPid.intValue();
			if (!isFast(code))
			{
				continue;
			}
			Long last = lastRequest.get(Integer.valueOf(code));
			long age = (last == null) ? Long.MAX_VALUE : now - last.longValue();
			if (oldest == null || age > oldestAge)
			{
				oldest = Integer.valueOf(code);
				oldestAge = age;
			}
		}
		return oldest;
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
