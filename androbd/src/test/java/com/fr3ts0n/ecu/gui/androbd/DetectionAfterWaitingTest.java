/*
 * Yaris Monitor - a car which was asleep when the link came up is detected once it answers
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
 * His point 4 after the push: he sometimes connects before he starts the engine. The
 * detection then never ran on that link, so the Honda has no filter, no engine address and
 * no fingerprint, and it cannot be recognised. The first good answer after that waiting
 * runs the detection once - ATH1, 0100, 0120, ATH0, "ECU detected", then live data - and
 * only once for the link. A stall while driving is not this case: the computers are known
 * by then and nothing is detected again.
 */
public class DetectionAfterWaitingTest
{
	private static final long START = 1_700_000_000_000L;

	/** the status right after the detection, before the live data starts */
	private ElmProt.STAT statusAfterTheDetection;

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

	private void honda()
	{
		link.answerDetectionFromTwoComputers("18DAF110", "18DAF11D");
		link.answerProtocol("AUTO, ISO 15765-4 (CAN 29/500)");
	}

	private void yaris()
	{
		link.answerProtocol("AUTO, ISO 9141-2");
	}

	/** the link comes up while the car says nothing, then the car answers */
	private List<String> asleepThenAnswers(String answer, long asleepMs)
	{
		prot.reset();
		if ("NO DATA".equals(answer))
		{
			link.noDataFrom(clock.nowMs);
		}
		else if ("UNABLE TO CONNECT".equals(answer))
		{
			link.carOff("UNABLE TO CONNECT", Long.MAX_VALUE);
		}
		else
		{
			link.refuseFrom(clock.nowMs);
		}
		link.advance(asleepMs);
		int mark = link.sentCount();
		if ("NO DATA".equals(answer))
		{
			link.noDataNoMore();
		}
		else if ("UNABLE TO CONNECT".equals(answer))
		{
			link.carOff("UNABLE TO CONNECT", clock.nowMs);
		}
		else
		{
			link.refuseNoMore();
		}
		link.advance(30000L);
		statusAfterTheDetection = prot.getStatus();
		/* the detection found the car; the service starts live data, as TripService does */
		prot.setService(ObdProt.OBD_SVC_DATA, false);
		link.advance(5000L);
		List<String> sent = link.sent();
		return sent.subList(Math.min(mark, sent.size()), sent.size());
	}

	private void assertDetectionRan(List<String> after, String where)
	{
		assertTrue(where + ": the list after the waiting was " + after,
			after.contains("ATH1"));
		assertTrue(where + ": the list after the waiting was " + after,
			after.contains("0100"));
		assertTrue(where + ": the list after the waiting was " + after,
			after.contains("0120"));
		assertTrue(where + ": the list after the waiting was " + after,
			after.contains("ATH0"));
		assertEquals(where + ": the status after the detection",
			ElmProt.STAT.ECU_DETECTED, statusAfterTheDetection);
		assertTrue(where + ": no live answer came", link.liveAnswers() > 0);
	}

	@Test
	public void asleepForSixtySecondsWithNoDataThenAnswers()
	{
		honda();
		assertDetectionRan(asleepThenAnswers("NO DATA", 60000L), "NO DATA, 60 s");
	}

	@Test
	public void asleepForThreeMinutesWithNoDataThenAnswers()
	{
		honda();
		assertDetectionRan(asleepThenAnswers("NO DATA", 180000L), "NO DATA, 180 s");
	}

	@Test
	public void asleepForSixtySecondsWithUnableToConnectThenAnswers()
	{
		honda();
		assertDetectionRan(asleepThenAnswers("UNABLE TO CONNECT", 60000L),
			"UNABLE TO CONNECT, 60 s");
	}

	@Test
	public void asleepForThreeMinutesWithUnableToConnectThenAnswers()
	{
		honda();
		assertDetectionRan(asleepThenAnswers("UNABLE TO CONNECT", 180000L),
			"UNABLE TO CONNECT, 180 s");
	}

	@Test
	public void refusingForSixtySecondsThenAnswers()
	{
		honda();
		assertDetectionRan(asleepThenAnswers("7F0122", 60000L), "7F 01 22, 60 s");
	}

	@Test
	public void refusingForThreeMinutesThenAnswers()
	{
		honda();
		assertDetectionRan(asleepThenAnswers("7F0122", 180000L), "7F 01 22, 180 s");
	}

	@Test
	public void theYarisIsDetectedToo()
	{
		yaris();
		assertDetectionRan(asleepThenAnswers("NO DATA", 60000L), "Yaris, NO DATA, 60 s");
	}

	@Test
	public void theFilterGoesToTheEngineOfTheHonda()
	{
		/* the eleven bit bus, where the engine is 7E8 and the second computer 7E9 */
		ObdProt.setCanProtocol(true);
		link.answerDetectionFromTwoComputers();
		link.answerWithHeaders(true);
		link.answerProtocol("AUTO, ISO 15765-4 (CAN 11/500)");
		asleepThenAnswers("NO DATA", 60000L);
		assertEquals("the filter after the detection, computers found: " + prot.getEcuAddresses(),
			0x7E8, link.filterAddress());
		/* the computers the detection found: the engine first, as b14's order */
		assertTrue("computers found: " + prot.getEcuAddresses(),
			prot.getEcuAddresses().contains(Integer.valueOf(0x7E8)));
		assertTrue("computers found: " + prot.getEcuAddresses(),
			prot.getEcuAddresses().contains(Integer.valueOf(0x7E9)));
	}

	@Test
	public void aStallWhileDrivingDoesNotDetectAgain()
	{
		honda();
		prot.reset();
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		int mark = link.sentCount();
		link.carOff("UNABLE TO CONNECT", clock.nowMs + 30000L);
		link.advance(30000L);
		link.advance(10000L);
		List<String> sent = link.sent();
		List<String> after = sent.subList(Math.min(mark, sent.size()), sent.size());
		assertTrue("a stall while driving detected again: " + after,
			!after.contains("ATH1"));
		assertEquals("the status after the stall", ElmProt.STAT.CONNECTED, prot.getStatus());
	}
}
