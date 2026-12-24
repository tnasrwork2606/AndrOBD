package com.fr3ts0n.ecu.prot.obd;

import com.fr3ts0n.ecu.ObdPid;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Vector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Poll groups and the TP / TP_B pair.
 */
class PollPlannerTest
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
		supported.add(new ObdPid(0x0C)); // rpm, fast
		supported.add(new ObdPid(0x0D)); // speed, fast
		supported.add(new ObdPid(0x11)); // TP, fast
		supported.add(new ObdPid(0x47)); // TP_B, fast
		supported.add(new ObdPid(0x4C)); // commanded throttle, medium
		supported.add(new ObdPid(0x05)); // coolant, slow
	}

	@AfterEach
	void tearDown()
	{
		// the planner is a static switch: hand it back off, as the app has it
		PollPlanner.setEnabled(false);
		PollPlanner.setPairEnabled(true);
	}

	@Test
	void groupsAreAssigned()
	{
		assertEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x0C));
		assertEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x47));
		assertEquals(PollPlanner.GROUP_MEDIUM, PollPlanner.groupOf(0x4C));
		assertEquals(PollPlanner.GROUP_SLOW, PollPlanner.groupOf(0x05));
		assertEquals(PollPlanner.GROUP_OTHER, PollPlanner.groupOf(0x99));
	}

	@Test
	void fastGroupIsRequestedFirst()
	{
		assertEquals(Integer.valueOf(0x0C), PollPlanner.choose(supported, 1000L));
		assertEquals(Integer.valueOf(0x0D), PollPlanner.choose(supported, 1100L));
	}

	@Test
	void tpAndTpBStayAdjacent()
	{
		PollPlanner.choose(supported, 1000L); // 0C
		PollPlanner.choose(supported, 1100L); // 0D
		assertEquals(Integer.valueOf(0x11), PollPlanner.choose(supported, 1200L));
		assertEquals(Integer.valueOf(0x47), PollPlanner.choose(supported, 1300L));
	}

	@Test
	void mediumGroupWaitsForItsPeriod()
	{
		long now = 1000L;
		PollPlanner.choose(supported, now); // 0C
		PollPlanner.choose(supported, now += 100L); // 0D
		PollPlanner.choose(supported, now += 100L); // 11
		PollPlanner.choose(supported, now += 100L); // 47
		PollPlanner.choose(supported, now += 100L); // 4C, medium, first time
		PollPlanner.choose(supported, now += 100L); // 05, slow, first time
		Integer next = PollPlanner.choose(supported, now + 100L);
		assertTrue(next.intValue() != 0x4C);
		assertTrue(next.intValue() != 0x05);
	}

	@Test
	void slowPeriodIsHonoured()
	{
		PollPlanner.setGroupPeriods(0L, 5000L, 30000L);
		PollPlanner.reset();
		// 0x06 is a slow reading that is not one of the three the cockpit
		// always shows, so it keeps the full slow period
		Vector<ObdPid> onlyTwo = new Vector<ObdPid>();
		onlyTwo.add(new ObdPid(0x06));
		onlyTwo.add(new ObdPid(0x0C));
		long now = 1000L;
		assertEquals(Integer.valueOf(0x0C), PollPlanner.choose(onlyTwo, now));
		assertEquals(Integer.valueOf(0x06), PollPlanner.choose(onlyTwo, now + 10L));
		long slowAskedAt = now + 10L;
		long firstSlowAfter = -1L;
		for (int i = 0; i < 40 && firstSlowAfter < 0; i++)
		{
			now += 1000L;
			Integer chosen = PollPlanner.choose(onlyTwo, now);
			if (chosen.intValue() == 0x06)
			{
				firstSlowAfter = now - slowAskedAt;
			}
			else
			{
				assertEquals(Integer.valueOf(0x0C), chosen);
			}
		}
		// the slow PID must not come back before its thirty seconds, and must come back
		assertTrue(firstSlowAfter >= 25000L, "came back after " + firstSlowAfter + " ms");
		assertTrue(firstSlowAfter > 0L && firstSlowAfter <= 35000L, "never came back");
	}

	@Test
	void wrappedIsReportedOnceEverythingWasAsked()
	{
		PollPlanner.choose(supported, 1000L);
		assertFalse(PollPlanner.wasWrapped());
		PollPlanner.choose(supported, 1100L);
		PollPlanner.choose(supported, 1200L);
		PollPlanner.choose(supported, 1300L);
		PollPlanner.choose(supported, 1400L);
		PollPlanner.choose(supported, 1500L);
		assertTrue(PollPlanner.wasWrapped());
	}
}
