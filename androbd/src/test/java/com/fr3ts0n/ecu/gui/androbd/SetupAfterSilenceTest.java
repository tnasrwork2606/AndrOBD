/*
 * Yaris Monitor - the setup after a long silence keeps its headers and finds both computers
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * His point 2 after the push: after 240 seconds of NO DATA and a reset, the setup sent
 * ATZ ATE0 ATL0 ATS0 ATAT0 ATSP0 0100 0120 without ATH1 and ATH0, and the status ended as
 * "Connected" instead of "ECU detected". The complete list has to be there in every case,
 * silence included, and the two computers have to be found after the reset.
 */
public class SetupAfterSilenceTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
		PollPlanner.setEnabled(true);
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		link.answerDetectionFromTwoComputers("18DAF110", "18DAF11D");
		link.answerProtocol("AUTO, ISO 15765-4 (CAN 29/500)");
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

	/** the car answers, then says nothing for four minutes, then it is there again */
	private List<String> silenceThenReset()
	{
		prot.reset();
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		link.noDataFrom(clock.nowMs);
		link.advance(240000L);
		int mark = link.sentCount();
		link.noDataNoMore();
		prot.reset();
		link.advance(30000L);
		List<String> sent = link.sent();
		return sent.subList(Math.min(mark, sent.size()), sent.size());
	}

	@Test
	public void theHeadersAreInTheSetupAfterTheSilence()
	{
		List<String> after = silenceThenReset();
		assertTrue("the list after the reset: " + after, after.contains("ATH1"));
		assertTrue("the list after the reset: " + after, after.contains("ATH0"));
	}

	@Test
	public void theStatusAfterTheSilenceIsEcuDetected()
	{
		silenceThenReset();
		assertEquals("the status after the reset", ElmProt.STAT.ECU_DETECTED, prot.getStatus());
	}

	/** one computer only: the same list and the same status after the silence */
	@Test
	public void oneComputerKeepsTheHeadersToo()
	{
		link = new BenchLink(prot, clock);
		link.answerProtocol("AUTO, ISO 9141-2");
		link.answerWithHeaders(true);
		prot.reset();
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		link.noDataFrom(clock.nowMs);
		link.advance(240000L);
		int mark = link.sentCount();
		link.noDataNoMore();
		prot.reset();
		link.advance(30000L);
		List<String> after = link.sent().subList(Math.min(mark, link.sentCount()), link.sentCount());
		assertTrue("the list after the reset: " + after, after.contains("ATH1"));
		assertTrue("the list after the reset: " + after, after.contains("ATH0"));
		assertEquals("the status after the reset", ElmProt.STAT.ECU_DETECTED, prot.getStatus());
	}

	/**
	 * The ignition comes on after three minutes of a car which is not there, which is his
	 * own case: the link comes up before the engine starts. Driven the way the app runs it,
	 * with the real ServiceSupervisor and a tick every second, so the setup, the detection
	 * and the live data are the app's own order. His review of 7428e4e4: 197cba74 found both
	 * computers here, and 7428e4e4 found none, because the queued ATH0 went out before the
	 * car had answered.
	 */
	@Test
	public void theIgnitionAfterThreeMinutesKeepsTheHeaders()
	{
		link = new BenchLink(prot, clock);
		link.answerDetectionFromTwoComputers("18DAF110", "18DAF11D");
		link.answerProtocol("AUTO, ISO 15765-4 (CAN 29/500)");
		ServiceSupervisor supervisor = new ServiceSupervisor();
		link.driveWith(supervisor);
		link.stopAutoDrive();
		link.answerWithHeaders(true);
		ObdProt.setCanProtocol(true);
		link.carOff("UNABLE TO CONNECT", Long.MAX_VALUE);
		prot.reset();
		run(link, 180000L);
		assertEquals("the setup is still waiting for the car", true, prot.isWaitingForCar());
		int masksBefore = 0;
		for (String one : link.sent())
		{
			if ("0100".equals(one))
			{
				masksBefore++;
			}
		}
		// the ignition comes on
		link.carOff("UNABLE TO CONNECT", clock.nowMs);
		run(link, 15000L);
		assertTrue("the engine 18DAF110 was not found, computers " + prot.getEcuAddresses(),
			prot.getEcuAddresses().contains(Integer.valueOf(0x18DAF110)));
		assertTrue("the second computer 18DAF11D was not found, computers "
			+ prot.getEcuAddresses(),
			prot.getEcuAddresses().contains(Integer.valueOf(0x18DAF11D)));
		int masksAfter = 0;
		for (String one : link.sent())
		{
			if ("0100".equals(one))
			{
				masksAfter++;
			}
		}
		/* his decision: the detection is asked again after the car answers, and here the
		   headers never went off, so the second detection is a 0100 with the headers on,
		   not a second ATH1. 197cba74 asks 0100 again here too and never asks ATH1
		   twice, so the count of ATH1 was the wrong measure for this case. */
		assertTrue("the detection did not run again after the ignition, 0100 "
			+ masksBefore + " -> " + masksAfter, masksAfter > masksBefore);
		assertTrue("no live data after the ignition", link.liveAnswers() > 0);
		assertTrue("the live data is not there after the ignition, " + LiveDataValues.text(),
			LiveDataValues.complete());
	}

	/** the clock moves, the protocol is ticked and the supervisor every second */
	private void run(BenchLink link, long ms)
	{
		long done = 0L;
		while (done < ms)
		{
			link.advance(250L);
			done += 250L;
			if (done % 1000L == 0L)
			{
				link.tickSupervisor();
			}
		}
	}
}
