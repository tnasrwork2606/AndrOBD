package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.ObdPid;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Vector;

/**
 * What the poll plan does to the readings at the answer rates an ELM adapter
 * really reaches, with PID 01 added to the slow group.
 * <p>
 * The planner is asked for the next PID the way the protocol asks it, at the
 * rate the adapter answers, and every PID it hands out is timed. The numbers
 * here are the ones in the report: the fast group rate, the longest gap of the
 * pedal and of PID 01, and how often a page would show "--".
 */
public class PollPlannerRateTest
{
	/** the rates the report measures */
	private static final double[] RATES = {39.0, 8.0, 5.0, 4.0, 3.0};

	/** the readings the cockpit pages always show */
	private static final int[] PAGE_PIDS = {0x0D, 0x0C, 0x04, 0x05, 0x42, 0x10, 0x11};

	private static final long WARMUP_MS = 30000L;
	private static final long MEASURE_MS = 120000L;

	@Before
	public void setUp()
	{
		// the trip service switches the planner on when it starts recording
		PollPlanner.reset();
		PollPlanner.setEnabled(true);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
	}

	/** one measurement of one rate */
	private static final class Result
	{
		double rate;
		double fastPerSecond;
		long longestPedalGap;
		long longestLampGap;
		double missingPageShare;
	}

	private Result measure(double rate)
	{
		PollPlanner.reset();
		boolean slow = rate < 9.0;
		// the same group periods TripService sets for each mode
		PollPlanner.setGroupPeriods(0L, slow ? 5000L : 1000L, slow ? 30000L : 5000L);

		Vector<ObdPid> pids = new Vector<ObdPid>();
		for (int pid : TripPids.REQUIRED)
		{
			pids.add(new ObdPid(pid));
		}
		Map<Integer, Long> lastSeen = new HashMap<Integer, Long>();
		Map<Integer, Long> longest = new HashMap<Integer, Long>();
		Map<Integer, Long> count = new HashMap<Integer, Long>();

		long step = Math.max(1L, Math.round(1000.0 / rate));
		long now = 0L;
		long end = WARMUP_MS + MEASURE_MS;
		while (now < end)
		{
			Integer pid = PollPlanner.choose(pids, now);
			now += step;
			if (pid == null || pid.intValue() == 0)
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
			if (now > WARMUP_MS)
			{
				Long seen = count.get(Integer.valueOf(code));
				count.put(Integer.valueOf(code),
					Long.valueOf(seen == null ? 1L : seen.longValue() + 1L));
			}
		}

		Result result = new Result();
		result.rate = rate;
		long fastCount = 0L;
		for (Map.Entry<Integer, Long> entry : count.entrySet())
		{
			if (PollPlanner.groupOf(entry.getKey().intValue()) == PollPlanner.GROUP_FAST)
			{
				fastCount += entry.getValue().longValue();
			}
		}
		result.fastPerSecond = fastCount * 1000.0 / MEASURE_MS;
		result.longestPedalGap = longestOf(longest, 0x49);
		result.longestLampGap = longestOf(longest, PollPlanner.PID_LAMP);

		// a page shows "--" when its reading is older than the limit of that
		// variable, which the graph uses: 2.5 times its normal interval, at least 3 s
		long missing = 0L;
		long total = 0L;
		for (int pid : PAGE_PIDS)
		{
			long interval = intervalOf(count, pid, MEASURE_MS);
			long limit = Math.max(3000L, Math.round(interval * 2.5));
			long gap = longestOf(longest, pid);
			total++;
			if (gap > limit)
			{
				missing++;
			}
		}
		result.missingPageShare = (double) missing / total;
		return result;
	}

	private static long longestOf(Map<Integer, Long> longest, int pid)
	{
		Long value = longest.get(Integer.valueOf(pid));
		return value == null ? 0L : value.longValue();
	}

	private static long intervalOf(Map<Integer, Long> count, int pid, long windowMs)
	{
		Long seen = count.get(Integer.valueOf(pid));
		if (seen == null || seen.longValue() < 2L)
		{
			return windowMs;
		}
		return windowMs / seen.longValue();
	}

	@Test
	public void everyRateKeepsThePagesAndThePedalAlive()
	{
		List<String> report = new ArrayList<String>();
		for (double rate : RATES)
		{
			Result result = measure(rate);
			report.add(String.format(java.util.Locale.US,
				"%.0f answers/s: fast %.1f/s, pedal gap %d ms, PID 01 gap %d ms,"
					+ " missing page values %.1f%%",
				Double.valueOf(result.rate), Double.valueOf(result.fastPerSecond),
				Long.valueOf(result.longestPedalGap), Long.valueOf(result.longestLampGap),
				Double.valueOf(result.missingPageShare * 100.0)));

			assertTrue("PID 01 is never further apart than ten seconds at " + rate
					+ " answers/s, was " + result.longestLampGap,
				result.longestLampGap <= 10000L);
			if (rate >= 4.0)
			{
				assertEquals("no page value goes missing at " + rate + " answers/s: "
					+ report.get(report.size() - 1), 0.0, result.missingPageShare, 0.0001);
				assertTrue("the pedal stays within nine seconds at " + rate
						+ " answers/s, was " + result.longestPedalGap,
					result.longestPedalGap <= 9000L);
			}
			else
			{
				assertTrue("at most half a percent of the page values are missing at "
						+ rate + " answers/s: " + report.get(report.size() - 1),
					result.missingPageShare <= 0.005);
			}
		}
		System.out.println(String.join("\n", report));
	}

	@Test
	public void pidOneIsInTheSlowGroupAndKeptAtTenSeconds()
	{
		assertEquals(PollPlanner.GROUP_SLOW, PollPlanner.groupOf(PollPlanner.PID_LAMP));
		PollPlanner.setGroupPeriods(0L, 5000L, 30000L);
		assertEquals("the lamp is kept at ten seconds even in slow mode",
			10000L, PollPlanner.periodOf(PollPlanner.PID_LAMP));
	}
}
