package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.ObdPid;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Vector;

/**
 * The planner and the live readings together, at the answer rates a real
 * adapter gives: no reading a page shows may fall back to "--" while answers
 * keep coming.
 */
public class LiveDataAgeTest
{
	/** the readings the cockpit pages show all the time */
	private static final int[] SHOWN = {0x04, 0x05, 0x42, 0x0C, 0x0D, 0x11};
	/** one minute of answers before anything is judged */
	private static final long WARM_UP_MS = 60000L;
	/** how long a run lasts */
	private static final long RUN_MS = 180000L;
	/** how often the pages look */
	private static final long SAMPLE_MS = 100L;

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

	/**
	 * Run the planner at a fixed answer rate, the way the service drives it.
	 *
	 * @return how many answers of the fast group arrived in the judged part
	 */
	private long run(double answersPerSecond, boolean judge)
	{
		SlowModePolicy slow = new SlowModePolicy();
		long now = 1000L;
		long stepMs = Math.max(1L, Math.round(1000.0 / answersPerSecond));
		long fastAnswers = 0L;
		long judgedMs = 0L;
		long gaps = 0L;
		while (now < RUN_MS)
		{
			boolean isSlow = slow.update(answersPerSecond);
			if (isSlow)
			{
				PollPlanner.setGroupPeriods(0L, 20000L, 30000L);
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
			if (PollPlanner.groupOf(pid.intValue()) == PollPlanner.GROUP_FAST)
			{
				fastAnswers++;
			}
			// the pages look between two answers
			if (judge && now > WARM_UP_MS)
			{
				judgedMs += stepMs;
				for (int shown : SHOWN)
				{
					if (Double.isNaN(LiveValues.value(shown, now)))
					{
						gaps++;
					}
				}
			}
			now += stepMs;
		}
		return judge ? gaps : fastAnswers;
	}

	@Test
	public void noShownReadingEverFallsBackAtAnyRate()
	{
		double[] rates = {39.0, 15.0, 8.0, 5.0, 3.0};
		for (double rate : rates)
		{
			PollPlanner.reset();
			LiveValues.clear();
			long gaps = run(rate, true);
			assertEquals("a shown reading went missing at " + rate + " answers per second",
				0L, gaps);
		}
	}

	@Test
	public void theSlowReadingsStayInsideTheirOwnLimit()
	{
		PollPlanner.reset();
		LiveValues.clear();
		run(3.0, false);
		// in slow mode the three always shown readings are kept ten seconds apart
		assertTrue(LiveValues.limitFor(0x05) >= 25000L);
		assertTrue(LiveValues.limitFor(0x42) >= 25000L);
		assertEquals(LiveValues.FAST_MAX_AGE_MS, LiveValues.limitFor(0x0C));
	}

	@Test
	public void theFastGroupRateDoesNotDropWhenTheSlowReadingsAreKeptCloser()
	{
		// without the ten second limit: the slow group stays at thirty seconds
		PollPlanner.setKeepPeriodMs(Long.MAX_VALUE / 4L);
		PollPlanner.reset();
		LiveValues.clear();
		long before = run(3.0, false);
		// with it
		PollPlanner.setKeepPeriodMs(PollPlanner.KEEP_MS);
		PollPlanner.reset();
		LiveValues.clear();
		long after = run(3.0, false);
		System.out.println("fast answers at 3/s: before " + before + ", after " + after);
		assertTrue("the fast group keeps at least nine tenths of its rate",
			after >= before * 9L / 10L);
	}

	@Test
	public void theThreeAlwaysShownReadingsAreKeptAtTenSecondsInSlowMode()
	{
		PollPlanner.setGroupPeriods(0L, 5000L, 30000L);
		assertEquals(10000L, PollPlanner.periodOf(0x04));
		assertEquals(10000L, PollPlanner.periodOf(0x05));
		assertEquals(10000L, PollPlanner.periodOf(0x42));
		// the other slow readings stay at thirty seconds
		assertEquals(30000L, PollPlanner.periodOf(0x06));
		// and the fast group is untouched
		assertEquals(0L, PollPlanner.periodOf(0x0C));
		assertFalse(PollPlanner.isKept(0x0C));
	}
}
