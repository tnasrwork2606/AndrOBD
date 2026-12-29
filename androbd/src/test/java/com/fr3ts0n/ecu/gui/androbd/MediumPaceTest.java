/*
 * Yaris Monitor - the pace of the pedal readings at his own PID count (point 4)
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.ObdPid;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Vector;

/**
 * His review of 1383992a, point 4: with his 45 PIDs at 19.2 answers a second the
 * pedal readings 49, 4A and 4C were 4.1 seconds old on average and 8.1 seconds at
 * worst, because a slow reading which is merely old is more overdue than a medium one
 * which is due, so a medium was almost never chosen.
 * <p>
 * The planner is asked for the next reading the way the protocol asks it, at the rate
 * his adapter answers, on a car without the throttle pair, and every reading is timed.
 * The numbers he measured with the rule are the ones asserted here.
 */
public class MediumPaceTest
{
	/** his link, measured: 19.2 answers a second */
	private static final long STEP_MS = 52L;
	private static final long WARMUP_MS = 30000L;
	private static final long MEASURE_MS = 60000L;

	/** the 45 readings his car announces */
	private static final int[] HIS_PIDS = {
		0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09,
		0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x15, 0x19, 0x1C, 0x1F, 0x21,
		0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34, 0x38, 0x3C, 0x3D, 0x3E, 0x3F,
		0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x49, 0x4A, 0x4C,
		0x55, 0x56, 0x57, 0x58};

	/** the four fast readings the cockpit always shows */
	private static final int[] FAST_FOUR = {0x0C, 0x0D, 0x10, 0x11};
	/** the medium three, the pedal readings */
	private static final int[] MEDIUM_THREE = {0x49, 0x4A, 0x4C};
	/** one slow reading which is not kept at ten seconds */
	private static final int PID_SLOW = 0x0E;

	@Before
	public void setUp()
	{
		PollPlanner.reset();
		PollPlanner.setEnabled(true);
		// his car has no second throttle sensor, so the pair rule is off
		PollPlanner.setPairEnabled(false);
		// the periods the trip service sets on a fast link
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setPairEnabled(true);
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
	}

	/** @return the longest gap of each reading, in ms, measured after the warm-up */
	private Map<Integer, Long> longestGaps()
	{
		Vector<ObdPid> pids = new Vector<ObdPid>();
		for (int pid : HIS_PIDS)
		{
			pids.add(new ObdPid(pid));
		}
		Map<Integer, Long> lastSeen = new HashMap<Integer, Long>();
		Map<Integer, Long> longest = new HashMap<Integer, Long>();
		long now = 0L;
		long end = WARMUP_MS + MEASURE_MS;
		while (now < end)
		{
			Integer pid = PollPlanner.choose(pids, now);
			now += STEP_MS;
			if (pid == null)
			{
				continue;
			}
			int code = pid.intValue();
			Long previous = lastSeen.get(Integer.valueOf(code));
			if (previous != null && now > WARMUP_MS)
			{
				long gap = now - previous.longValue();
				Long best = longest.get(Integer.valueOf(code));
				if (best == null || gap > best.longValue())
				{
					longest.put(Integer.valueOf(code), Long.valueOf(gap));
				}
			}
			lastSeen.put(Integer.valueOf(code), Long.valueOf(now));
		}
		return longest;
	}

	/** @return the longest gap of every reading he watches, as the report quotes it */
	private static String report(Map<Integer, Long> longest)
	{
		StringBuilder text = new StringBuilder();
		for (int pid : HIS_PIDS)
		{
			text.append(String.format(Locale.US, "%02X=%d ", Integer.valueOf(pid),
				Long.valueOf(gapOf(longest, pid))));
		}
		return text.toString();
	}

	private static long gapOf(Map<Integer, Long> longest, int pid)
	{
		Long value = longest.get(Integer.valueOf(pid));
		return value == null ? Long.MAX_VALUE : value.longValue();
	}

	/**
	 * The pedal readings come round every 1.04 seconds with the rule, instead of 4.1
	 * seconds on average and 8.1 seconds at worst.
	 */
	@Test
	public void thePedalReadingsComeRoundEverySecond()
	{
		Map<Integer, Long> longest = longestGaps();
		System.out.println("longest gaps at 19.2 answers/s: " + report(longest));
		StringBuilder report = new StringBuilder();
		for (int pid : MEDIUM_THREE)
		{
			report.append(String.format(Locale.US, " %02X longest %d ms;", Integer.valueOf(pid),
				Long.valueOf(gapOf(longest, pid))));
			assertTrue("PID " + Integer.toHexString(pid) + " comes round at most every"
				+ " 1.3 s at 19.2 answers/s, was " + gapOf(longest, pid) + " ms:"
				+ report, gapOf(longest, pid) <= 1300L);
		}
	}

	/** and the four fast readings keep their own rate, about 0.31 s */
	@Test
	public void theFastReadingsKeepTheirOwnRate()
	{
		Map<Integer, Long> longest = longestGaps();
		StringBuilder report = new StringBuilder();
		for (int pid : FAST_FOUR)
		{
			report.append(String.format(Locale.US, " %02X longest %d ms;", Integer.valueOf(pid),
				Long.valueOf(gapOf(longest, pid))));
			assertTrue("PID " + Integer.toHexString(pid) + " is at most 0.7 s old at"
				+ " 19.2 answers/s, was " + gapOf(longest, pid) + " ms:" + report,
				gapOf(longest, pid) <= 700L);
		}
	}

	/** and the slow group still comes round, about every 9.2 s */
	@Test
	public void theSlowGroupStillComesRound()
	{
		Map<Integer, Long> longest = longestGaps();
		long gap = gapOf(longest, PID_SLOW);
		assertTrue("PID 0E comes round at most every 11 s at 19.2 answers/s, was "
			+ gap + " ms", gap <= 11000L);
	}
}
