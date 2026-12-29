/*
 * Yaris Monitor - the medium readings on a CAN car
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import com.fr3ts0n.ecu.ObdPid;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Vector;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * His point 7: on the BMW the throttle (49) was 7.1 seconds old, and the graph had
 * a point only every seven seconds. The medium readings have a one second period,
 * but the fast group took three of every four turns and the slow group the fourth,
 * so 49, 4A and 4C were served only when nothing else wanted the line.
 * <p>
 * The planner is asked here at the rate his BMW really answered: nineteen answers a
 * second for ten seconds, on a car without the throttle pair.
 */
class PollPlannerMediumTest
{
	/** the fast readings of a car without the throttle pair */
	private static final int[] FAST = {0x0C, 0x0D, 0x10, 0x11};
	/** the medium readings */
	private static final int[] MEDIUM = {0x49, 0x4A, 0x4C};
	/** a few slow ones, so the fourth turn has somewhere to go */
	private static final int[] SLOW = {0x05, 0x0E, 0x0F, 0x04};

	private Vector<ObdPid> supported;

	@BeforeEach
	void setUp()
	{
		PollPlanner.setEnabled(true);
		PollPlanner.setPairEnabled(false);
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
		PollPlanner.reset();
		supported = new Vector<ObdPid>();
		for (int pid : FAST)
		{
			supported.add(new ObdPid(pid));
		}
		for (int pid : MEDIUM)
		{
			supported.add(new ObdPid(pid));
		}
		for (int pid : SLOW)
		{
			supported.add(new ObdPid(pid));
		}
	}

	@AfterEach
	void tearDown()
	{
		PollPlanner.setEnabled(false);
		PollPlanner.setPairEnabled(true);
	}

	/**
	 * @param answersPerSecond the rate the adapter answers at
	 * @param seconds how long the drive lasts
	 * @return how often each PID was asked for
	 */
	private Map<Integer, Integer> drive(int answersPerSecond, int seconds)
	{
		Map<Integer, Integer> asked = new HashMap<Integer, Integer>();
		long step = 1000L / answersPerSecond;
		long now = 1000L;
		for (int i = 0; i < answersPerSecond * seconds; i++)
		{
			Integer chosen = PollPlanner.choose(supported, now);
			if (chosen != null)
			{
				Integer count = asked.get(chosen);
				asked.put(chosen, Integer.valueOf(count == null ? 1 : count.intValue() + 1));
			}
			now += step;
		}
		return asked;
	}

	private static int count(Map<Integer, Integer> asked, int pid)
	{
		Integer value = asked.get(Integer.valueOf(pid));
		return value == null ? 0 : value.intValue();
	}

	@Test
	void theMediumReadingsArriveAboutOnceASecond()
	{
		Map<Integer, Integer> asked = drive(19, 10);
		for (int pid : MEDIUM)
		{
			int times = count(asked, pid);
			assertTrue(times >= 8 && times <= 12,
				"PID " + Integer.toHexString(pid) + " was asked " + times
					+ " times in ten seconds, not about once a second: " + asked);
		}
	}

	@Test
	void theFastReadingsKeepTheirOwnRate()
	{
		Map<Integer, Integer> asked = drive(19, 10);
		for (int pid : FAST)
		{
			int times = count(asked, pid);
			// four fast readings at nineteen answers a second: about four each second
			assertTrue(times >= 25,
				"PID " + Integer.toHexString(pid) + " was asked only " + times
					+ " times in ten seconds: " + asked);
		}
	}
}
