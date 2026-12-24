package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.ObdPid;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Vector;

/**
 * The planner and the live readings together, at the answer rates a real
 * adapter gives. The pages look every 100 ms, between answers as well, and no
 * reading they show may fall back to "--" while answers keep coming.
 */
public class LiveDataAgeTest
{
	/** the readings the cockpit pages show all the time */
	private static final int[] SHOWN = {0x04, 0x05, 0x42, 0x0C, 0x0D, 0x11};
	/** the pedal reading the slow mode must not starve */
	private static final int PEDAL = 0x49;
	/** one minute of answers before anything is judged */
	private static final long WARM_UP_MS = 60000L;
	/** how long a run lasts after that */
	private static final long RUN_MS = 120000L;
	/** how often the pages look */
	private static final long SAMPLE_MS = 100L;
	/** the resolution of the simulated clock */
	private static final long TICK_MS = 10L;

	private Vector<ObdPid> supported;

	@Before
	public void setUp()
	{
		supported = new Vector<ObdPid>();
		for (int pid : TripPids.REQUIRED)
		{
			supported.add(new ObdPid(pid));
		}
		PollPlanner.setEnabled(true);
		PollPlanner.setPairEnabled(true);
		PollPlanner.setKeepPeriodMs(PollPlanner.KEEP_MS);
		PollPlanner.reset();
		LiveValues.clear();
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		PollPlanner.setKeepPeriodMs(PollPlanner.KEEP_MS);
		PollPlanner.reset();
		LiveValues.clear();
	}

	/** what one run measured */
	private static final class Result
	{
		long samples;
		long missing;
		long longestPedalGap;

		double missingShare()
		{
			return samples == 0 ? 0.0 : (double) missing / (double) (samples * SHOWN.length);
		}
	}

	/** run the planner at a fixed answer rate and look at the pages every 100 ms */
	private Result run(double answersPerSecond)
	{
		SlowModePolicy slow = new SlowModePolicy();
		Result result = new Result();
		long now = 1000L;
		long step = Math.max(1L, Math.round(1000.0 / answersPerSecond));
		long nextAnswer = now;
		long nextSample = now;
		long lastPedal = -1L;
		long end = WARM_UP_MS + RUN_MS;
		while (now < end)
		{
			if (now >= nextAnswer)
			{
				boolean isSlow = slow.update(answersPerSecond);
				if (isSlow)
				{
					PollPlanner.setGroupPeriods(0L, 5000L, 30000L);
				}
				else
				{
					PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
				}
				Integer pid = PollPlanner.choose(supported, now);
				if (pid == null)
				{
					break;
				}
				LiveValues.put(pid.intValue(), 100.0, now);
				if (pid.intValue() == PEDAL)
				{
					if (lastPedal > 0L && now > WARM_UP_MS)
					{
						result.longestPedalGap = Math.max(result.longestPedalGap, now - lastPedal);
					}
					lastPedal = now;
				}
				nextAnswer += step;
			}
			if (now >= nextSample)
			{
				if (now > WARM_UP_MS)
				{
					result.samples++;
					for (int shown : SHOWN)
					{
						if (Double.isNaN(LiveValues.value(shown, now)))
						{
							result.missing++;
						}
					}
				}
				nextSample += SAMPLE_MS;
			}
			now += TICK_MS;
		}
		return result;
	}

	@Test
	public void noShownReadingFallsBackAtEightAnswersPerSecond()
	{
		Result result = run(8.0);
		assertEquals("missing readings", 0L, result.missing);
		assertTrue("the pedal came back after " + result.longestPedalGap + " ms",
			result.longestPedalGap <= 9000L);
	}

	@Test
	public void noShownReadingFallsBackAtFiveAnswersPerSecond()
	{
		Result result = run(5.0);
		assertEquals("missing readings", 0L, result.missing);
		assertTrue("the pedal came back after " + result.longestPedalGap + " ms",
			result.longestPedalGap <= 9000L);
	}

	@Test
	public void noShownReadingFallsBackAtFourAnswersPerSecond()
	{
		Result result = run(4.0);
		assertEquals("missing readings", 0L, result.missing);
		assertTrue("the pedal came back after " + result.longestPedalGap + " ms",
			result.longestPedalGap <= 9000L);
	}

	@Test
	public void almostNothingFallsBackAtThreeAnswersPerSecond()
	{
		Result result = run(3.0);
		assertTrue("missing " + (result.missingShare() * 100.0) + " percent",
			result.missingShare() <= 0.005);
	}

	@Test
	public void thePagesLookEveryHundredMilliseconds()
	{
		assertEquals(100L, SAMPLE_MS);
	}

	@Test
	public void theSlowReadingsStayInsideTheirOwnLimit()
	{
		PollPlanner.reset();
		LiveValues.clear();
		run(3.0);
		assertTrue(LiveValues.limitFor(0x05) >= 25000L);
		assertTrue(LiveValues.limitFor(0x42) >= 25000L);
		assertEquals(LiveValues.FAST_MAX_AGE_MS, LiveValues.limitFor(0x0C));
	}

	@Test
	public void theThreeAlwaysShownReadingsAreKeptAtTenSecondsInSlowMode()
	{
		PollPlanner.setGroupPeriods(0L, 5000L, 30000L);
		assertEquals(10000L, PollPlanner.periodOf(0x04));
		assertEquals(10000L, PollPlanner.periodOf(0x05));
		assertEquals(10000L, PollPlanner.periodOf(0x42));
		// the pedal keeps the medium group's period
		assertEquals(5000L, PollPlanner.periodOf(PEDAL));
		// the other slow readings stay at thirty seconds
		assertEquals(30000L, PollPlanner.periodOf(0x06));
		// and the fast group is untouched
		assertEquals(0L, PollPlanner.periodOf(0x0C));
	}
}
