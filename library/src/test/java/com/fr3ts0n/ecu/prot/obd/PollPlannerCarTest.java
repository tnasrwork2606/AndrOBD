package com.fr3ts0n.ecu.prot.obd;

import com.fr3ts0n.ecu.ObdPid;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Vector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PID 47 is a fast reading on the Yaris only.
 * <p>
 * His review: LiveValues.isFast changed, but PollPlanner did not - 0x47 was still
 * in FAST_PIDS and still paired with 0x11, so the BMW and the Honda were asked for
 * it at full speed. The real planner is asked here, with the car given to it.
 */
class PollPlannerCarTest
{
	private Vector<ObdPid> supported;

	@BeforeEach
	void setUp()
	{
		PollPlanner.setEnabled(true);
		PollPlanner.setPairEnabled(true);
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
		PollPlanner.reset();
		supported = new Vector<ObdPid>();
		supported.add(new ObdPid(0x0C));
		supported.add(new ObdPid(0x0D));
		supported.add(new ObdPid(0x11));
		supported.add(new ObdPid(0x47));
		supported.add(new ObdPid(0x05));
	}

	@AfterEach
	void tearDown()
	{
		PollPlanner.setEnabled(false);
		PollPlanner.setPairEnabled(true);
	}

	/**
	 * @param from the moment to start from
	 * @return the request which the planner makes right after the throttle, or
	 *         null when the throttle is never chosen
	 */
	private Integer afterTheThrottle(long from)
	{
		long now = from;
		for (int i = 0; i < 60; i++)
		{
			Integer chosen = PollPlanner.choose(supported, now);
			now += 100L;
			if (chosen != null && chosen.intValue() == 0x11)
			{
				return PollPlanner.choose(supported, now);
			}
		}
		return null;
	}

	@Test
	void onTheYarisPid47IsAFastReadingAndFollowsTheThrottle()
	{
		assertEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x47));
		assertEquals(Integer.valueOf(0x47), afterTheThrottle(1000L),
			"the second throttle sensor follows the first");
	}

	@Test
	void onAnotherCarPid47LeavesTheFastGroup()
	{
		PollPlanner.setPairEnabled(false);
		assertNotEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x47),
			"it is not a fast reading on another car");
	}

	@Test
	void onAnotherCarPid47IsNotPairedWithTheThrottle()
	{
		PollPlanner.setPairEnabled(false);
		PollPlanner.reset();
		assertNotEquals(Integer.valueOf(0x47), afterTheThrottle(1000L),
			"no second throttle reading right after the first");
	}

	@Test
	void theCarChangeTakesEffectAtOnce()
	{
		assertEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x47));
		PollPlanner.setPairEnabled(false);
		assertTrue(PollPlanner.groupOf(0x47) != PollPlanner.GROUP_FAST,
			"the car change takes effect without a reconnect");
		PollPlanner.setPairEnabled(true);
		assertEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x47),
			"and back for the Yaris");
	}
}
