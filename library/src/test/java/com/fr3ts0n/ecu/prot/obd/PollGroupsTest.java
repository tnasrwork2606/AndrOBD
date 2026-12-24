package com.fr3ts0n.ecu.prot.obd;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The cockpit adds no request of its own, and the readings it shows keep their
 * group: rpm, speed, air flow and both throttle sensors stay fast, while load,
 * coolant and module voltage stay in the slow group.
 */
class PollGroupsTest
{
	@Test
	void theFastReadingsStayFast()
	{
		assertEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x0C));
		assertEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x0D));
		assertEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x10));
		assertEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x11));
		assertEquals(PollPlanner.GROUP_FAST, PollPlanner.groupOf(0x47));
	}

	@Test
	void loadCoolantAndVoltageStaySlow()
	{
		assertEquals(PollPlanner.GROUP_SLOW, PollPlanner.groupOf(0x04));
		assertEquals(PollPlanner.GROUP_SLOW, PollPlanner.groupOf(0x05));
		assertEquals(PollPlanner.GROUP_SLOW, PollPlanner.groupOf(0x42));
	}

	@Test
	void theThreeReadingsTheCockpitAlwaysShowsAreKeptAtTenSeconds()
	{
		PollPlanner.setGroupPeriods(0L, 5000L, 30000L);
		assertEquals(10000L, PollPlanner.periodOf(0x04));
		assertEquals(10000L, PollPlanner.periodOf(0x05));
		assertEquals(10000L, PollPlanner.periodOf(0x42));
		// the other slow readings stay as they were
		assertEquals(30000L, PollPlanner.periodOf(0x06));
		// and in the normal mode nothing changes
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
		assertEquals(5000L, PollPlanner.periodOf(0x05));
	}

	@Test
	void theSlowGroupIsPolledLessOftenThanTheFastOne()
	{
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
		assertEquals(0L, PollPlanner.periodOf(0x0C));
		assertEquals(5000L, PollPlanner.periodOf(0x05));
		assertTrue(PollPlanner.periodOf(0x05) > PollPlanner.periodOf(0x0C));
	}
}
