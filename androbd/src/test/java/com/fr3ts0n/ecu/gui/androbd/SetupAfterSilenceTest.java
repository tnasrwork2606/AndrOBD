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

	/** the ignition comes on after three minutes of a car which is not there */
	@Test
	public void theIgnitionAfterThreeMinutesKeepsTheHeaders()
	{
		/* his case: the link comes up before the engine starts, so the detection never ran
		   on this link and the first good answer has to find the computers */
		link.carOff("UNABLE TO CONNECT", Long.MAX_VALUE);
		prot.reset();
		link.advance(180000L);
		int mark = link.sentCount();
		link.carOff("UNABLE TO CONNECT", clock.nowMs);
		link.advance(30000L);
		List<String> after = link.sent().subList(Math.min(mark, link.sentCount()),
			link.sentCount());
		assertTrue("the list after the ignition: " + after, after.contains("ATH1"));
		assertTrue("the list after the ignition: " + after, after.contains("ATH0"));
		assertEquals("the status after the ignition", ElmProt.STAT.ECU_DETECTED,
			prot.getStatus());
	}
}
