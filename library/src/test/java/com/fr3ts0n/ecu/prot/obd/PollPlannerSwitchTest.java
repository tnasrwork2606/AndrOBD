package com.fr3ts0n.ecu.prot.obd;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The planner is a switch the trip recorder owns.
 * <p>
 * Off is the state everything else in the app sees: the supported PID list is
 * requested in its original order. On is only for a running recorder, and it
 * reorders the very first request, so switching it back off has to restore the
 * original order completely.
 */
class PollPlannerSwitchTest
{
	/** 0x00 answer: PIDs 1,3,4,5,6,7,11,12,13,14,15,17,19,21,28,30 */
	private static final String SUPPORTED_00 = "4100BE3EA817AA";
	/** 0x40 answer: TP_B (0x47) is supported */
	private static final String SUPPORTED_40 = "414002000000";

	private ElmProt prot;

	@BeforeEach
	void setUp()
	{
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
		PollPlanner.setPairEnabled(true);
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
		ObdProt.resetFixedPid();
		prot = new ElmProt();
	}

	@AfterEach
	void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.resetFixedPid();
	}

	private void learnSupportedPids()
	{
		prot.setService(ObdProt.OBD_SVC_DATA);
		prot.handleTelegram(SUPPORTED_00.toCharArray());
		prot.handleTelegram(SUPPORTED_40.toCharArray());
	}

	@Test
	void thePlannerIsOffUntilARecorderAsksForIt()
	{
		assertFalse(PollPlanner.isEnabled());
	}

	@Test
	void plannerOffKeepsTheOriginalOrder()
	{
		learnSupportedPids();
		assertEquals(Integer.valueOf(1), prot.getNextSupportedPid());
		assertEquals(Integer.valueOf(3), prot.getNextSupportedPid());
		assertEquals(Integer.valueOf(4), prot.getNextSupportedPid());
		assertEquals(Integer.valueOf(5), prot.getNextSupportedPid());
	}

	@Test
	void plannerOnAsksForTheFastPidsFirst()
	{
		learnSupportedPids();
		PollPlanner.setEnabled(true);
		// rpm (12) is the first fast PID in the supported list, not PID 1
		assertEquals(Integer.valueOf(12), prot.getNextSupportedPid());
		assertEquals(Integer.valueOf(13), prot.getNextSupportedPid());
	}

	@Test
	void plannerOnKeepsTpAndTpBAdjacent()
	{
		learnSupportedPids();
		PollPlanner.setEnabled(true);
		int first = prot.getNextSupportedPid().intValue();
		int second = prot.getNextSupportedPid().intValue();
		int third = prot.getNextSupportedPid().intValue();
		// fast group first: rpm, speed, then the throttle pair
		assertEquals(0x0C, first);
		assertEquals(0x0D, second);
		assertEquals(0x11, third);
		assertEquals(Integer.valueOf(0x47), prot.getNextSupportedPid());
	}

	@Test
	void switchingThePlannerOffRestoresTheOriginalOrder()
	{
		learnSupportedPids();
		PollPlanner.setEnabled(true);
		prot.getNextSupportedPid();
		prot.getNextSupportedPid();
		// this is what the service does when the recorder stops
		PollPlanner.setEnabled(false);
		assertFalse(PollPlanner.isEnabled());
		assertEquals(Integer.valueOf(1), prot.getNextSupportedPid());
		assertEquals(Integer.valueOf(3), prot.getNextSupportedPid());
	}

	@Test
	void freezeFrameKeepsTheOriginalOrderEvenWithThePlannerOn()
	{
		learnSupportedPids();
		PollPlanner.setEnabled(true);
		// the planner would take rpm first; freeze frame must not use it
		ObdProt.setFixedPid(new int[]{0x01, 0x0C});
		try
		{
			prot.setService(ObdProt.OBD_SVC_FREEZEFRAME);
			// a service change clears the list, so the car is asked which PIDs it
			// supports for this service before anything is polled
			assertEquals(Integer.valueOf(0), prot.getNextSupportedPid());
			prot.handleTelegram("4200BE3EA817AA".toCharArray());
			// freeze frame: the original order of the car's list, PID 1 first
			assertEquals(Integer.valueOf(1), prot.getNextSupportedPid());
			assertEquals(Integer.valueOf(12), prot.getNextSupportedPid());
			// live data with the same fixed codes and the planner on takes rpm
			// first, which is exactly what freeze frame must not do. The car is
			// not asked again straight away, because it was just asked for the
			// freeze frame list.
			prot.setService(ObdProt.OBD_SVC_DATA);
			assertEquals(Integer.valueOf(12), prot.getNextSupportedPid());
		}
		finally
		{
			ObdProt.resetFixedPid();
		}
	}
}
