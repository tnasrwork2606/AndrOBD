/*
 * Yaris Monitor - the supported list is asked once with the filter on, and no more
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.ecu.prot.obd.SupportedPids;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * His review after b14: with two computers on the bus, every 0100 asked without a filter
 * is answered by both, and the last answer is the one the list of supported PIDs is built
 * from. So the list is asked again once the filter is on the engine - once, not twice, and
 * not again when a page comes back to the live data.
 */
public class MaskAfterFilterTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long STEP_MS = 250L;
	private static final long TICK_MS = 1000L;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;
	private ServiceSupervisor supervisor;
	private long sinceTickMs;

	@Before
	public void setUp()
	{
		PollPlanner.setEnabled(true);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
	}

	/** his Honda: two computers on a 29 bit CAN bus, the engine at 18DAF111 */
	private void newBench()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.resetLinkState();
		ObdProt.resetFixedPid();
		ObdProt.readiness().reset();
		PollPlanner.reset();
		SupportedPids.reset();
		PollPlanner.setEnabled(true);
		LiveDataValues.clearAll();
		sinceTickMs = 0L;
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		supervisor = new ServiceSupervisor();
		link.driveWith(supervisor);
		link.stopAutoDrive();
		link.setStepMs(STEP_MS);
		link.answerEvery(STEP_MS);
		ObdProt.setCanProtocol(true);
		link.answerDetectionFromTwoComputers("18DAF111", "18DAF11D");
		link.answerWithHeaders(true);
		link.answerProtocol("AUTO, ISO 15765-4 (CAN 29/500)");
	}

	private void run(long ms)
	{
		long done = 0L;
		while (done < ms)
		{
			link.advance(STEP_MS);
			done += STEP_MS;
			sinceTickMs += STEP_MS;
			if (sinceTickMs >= TICK_MS)
			{
				sinceTickMs -= TICK_MS;
				link.tickSupervisor();
			}
		}
	}

	/** @return the position of the first command, -1 when it was never sent */
	private int first(List<String> sent, String command)
	{
		for (int i = 0; i < sent.size(); i++)
		{
			if (command.equals(sent.get(i)))
			{
				return i;
			}
		}
		return -1;
	}

	/** @return how often a command was sent from a position on */
	private int countFrom(List<String> sent, int from, String command)
	{
		int count = 0;
		for (int i = Math.max(0, from); i < sent.size(); i++)
		{
			if (command.equals(sent.get(i)))
			{
				count++;
			}
		}
		return count;
	}

	private void connected()
	{
		long waited = 0L;
		while (link.liveAnswers() == 0 && waited < 30000L)
		{
			run(STEP_MS);
			waited += STEP_MS;
		}
		assertTrue("the car was not found, status " + prot.getStatus(),
			link.liveAnswers() > 0);
		run(5000L);
	}

	/** the list is asked once with the filter on, and the car's data follows it */
	@Test(timeout = 60000)
	public void aNormalConnectionAsksTheListOnceWithTheFilterOn()
	{
		newBench();
		prot.reset();
		connected();
		List<String> sent = link.sent();
		int atcra = first(sent, "ATCRA18DAF111");
		assertTrue("the filter was never set to the engine: " + sent, atcra >= 0);
		assertEquals("0100 after the filter: " + sent,
			1, countFrom(sent, atcra, "0100"));
		assertEquals("0120 after the filter: " + sent,
			1, countFrom(sent, atcra, "0120"));
		assertEquals("the filter is not on the engine", 0x18DAF111, link.filterAddress());
		assertTrue("the live data is not there, " + LiveDataValues.text(),
			LiveDataValues.complete());
	}

	/** the engine's own answer is the one the fingerprint keeps */
	@Test(timeout = 60000)
	public void theEngineKeepsItsOwnAnswer()
	{
		newBench();
		prot.reset();
		connected();
		assertEquals("the engine's own 0100 answer", "BE3FA813",
			SupportedPids.answer(0, "18DAF111"));
	}

	/** a page of the app and back to the live data: no 0100 is asked again */
	@Test(timeout = 60000)
	public void aPageAndBackAsksNoListAgain()
	{
		newBench();
		prot.reset();
		connected();
		int masksBefore = countFrom(link.sent(), 0, "0100");
		prot.setService(ObdProt.OBD_SVC_VEH_INFO, true);
		run(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		run(5000L);
		List<String> sent = link.sent();
		int masksAfter = countFrom(sent, 0, "0100");
		/* The app asks the mask once when a service starts, as it always did and as
		   197cba74 does: that is the one more. The fix must add none on top of it, so
		   the count grows by exactly one for the page and back. */
		assertEquals("0100 on the page and back: " + sent,
			masksBefore + 1, masksAfter);
		/* the filter is not set again on the way back, so the path of the fix does not
		   run here at all */
		assertEquals("ATCRA on the page and back: " + sent,
			1, countFrom(sent, 0, "ATCRA18DAF111"));
		assertTrue("the live data is not there after the page, " + LiveDataValues.text(),
			LiveDataValues.complete());
	}
}
