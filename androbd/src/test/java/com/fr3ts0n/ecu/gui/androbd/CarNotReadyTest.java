/*
 * Yaris Monitor - the car is not ready before the engine starts
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.CarReadiness;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His point 1 after b14: he connected before he started the engine, the car refused
 * everything with NRC 0x22, the service was switched off and the supervisor started it
 * again, again and again. Now a car which refuses the supported-PID request, or three
 * different PIDs in a row, is "not ready": only 0100 is asked, once every two seconds,
 * and the first good answer puts everything back.
 */
public class CarNotReadyTest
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
		ObdProt.refusedPids().clear();
		ObdProt.readiness().reset();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		PollPlanner.setEnabled(true);
		prot.reset();
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.refusedPids().clear();
		ObdProt.readiness().reset();
	}

	/** @return the requests of the service 01 which went out since the mark */
	private List<String> requestsSince(int mark)
	{
		List<String> out = new ArrayList<String>();
		for (String one : link.sent().subList(mark, link.sent().size()))
		{
			if (one.startsWith("01") && one.length() >= 4)
			{
				out.add(one.substring(0, 4));
			}
		}
		return out;
	}

	@Test
	public void aRefusedSupportedRequestMeansTheCarIsNotReady()
	{
		link.answerFor("0100", "7F0122");
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(6000L);

		assertFalse("the car is not ready", ObdProt.isCarReady());
		assertEquals("the service is not switched off", ObdProt.OBD_SVC_DATA, prot.getService());
	}

	@Test
	public void aCarWhichIsNotReadyIsAskedOnlyForTheSupportedPids()
	{
		link.answerFor("0100", "7F0122");
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(4000L);
		int mark = link.sent().size();
		long from = clock.now();
		link.advance(20000L);
		long span = clock.now() - from;

		List<String> asked = requestsSince(mark);
		assertFalse("it keeps asking something: " + asked, asked.isEmpty());
		for (String one : asked)
		{
			assertEquals("and only the supported-PID request: " + asked, "0100", one);
		}
		// one request every two seconds of the bench clock, whatever step it uses
		long expected = span / CarReadiness.ASK_MS;
		int count = asked.size();
		assertTrue("about one every two seconds: " + count + " in " + span + " ms",
			count >= expected - 1 && count <= expected + 1);
	}

	@Test
	public void theFirstGoodAnswerBringsEverythingBack()
	{
		link.answerFor("0100", "7F0122");
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(10000L);
		assertFalse("not ready before the engine starts", ObdProt.isCarReady());

		// the engine starts: the car answers its supported PIDs again
		link.answerFor("0100", "4100BE3FA813");
		link.advance(3000L);

		assertTrue("ready again within three seconds", ObdProt.isCarReady());
		int mark = link.sent().size();
		link.advance(5000L);
		List<String> asked = requestsSince(mark);
		boolean moreThanTheMask = false;
		for (String one : asked)
		{
			if (!"0100".equals(one))
			{
				moreThanTheMask = true;
			}
		}
		assertTrue("and the plan asks the other PIDs again: " + asked, moreThanTheMask);
	}

	@Test
	public void threeDifferentPidsInARowMeanTheCarIsNotReady()
	{
		CarReadiness readiness = ObdProt.readiness();
		long now = clock.now();
		assertFalse("one refusal is not enough", readiness.onPidRefused(0x0C, now));
		assertFalse("two are not enough either", readiness.onPidRefused(0x0D, now));
		assertTrue("three different ones are", readiness.onPidRefused(0x10, now));
		assertFalse("and the car is not ready", readiness.isReady());
		assertTrue("a good answer brings it back", readiness.onGoodAnswer(now));
		assertTrue("and it is ready", readiness.isReady());
	}

	@Test
	public void engineOffForAMinuteAndThenOn()
	{
		// he connects, then starts the engine a minute later
		link.answerFor("0100", "7F0122");
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(60000L);

		assertFalse("not ready while the engine is off", ObdProt.isCarReady());
		assertEquals("the service is not switched off", ObdProt.OBD_SVC_DATA, prot.getService());

		// the engine starts
		link.answerFor("0100", "4100BE3FA813");
		link.advance(3000L);

		assertTrue("ready within three seconds of the engine starting",
			ObdProt.isCarReady());
		int mark = link.sent().size();
		link.advance(5000L);
		boolean other = false;
		for (String one : requestsSince(mark))
		{
			if (!"0100".equals(one))
			{
				other = true;
			}
		}
		assertTrue("and the live data is asked again: " + requestsSince(mark), other);
	}

	@Test
	public void theFaultCodesPageSaysTheCarIsNotReady()
	{
		link.answerFor("0100", "7F0122");
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		assertFalse("the car is off", ObdProt.isCarReady());

		List<String> header = CodePage.header(new CodePage.Read().reading());
		assertEquals("one line", 1, header.size());
		assertEquals("and it is the page's own words", CarNotReadyText.MESSAGE,
			header.get(0));
		assertEquals("which he asked for", "Car not ready. Start the engine", header.get(0));
	}

	@Test
	public void aRefusalJustAfterTheFaultCodesPageOpened()
	{
		// the engine is off, the page is opened, and the car refuses what the page asks
		link.answerFor("0100", "7F0122");
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);

		link.answerFor("03", "7F0322");
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(2000L);

		assertFalse("the car is not ready", ObdProt.isCarReady());
		List<String> header = CodePage.header(new CodePage.Read().reading());
		assertEquals("the page says so, and not an empty list", CarNotReadyText.MESSAGE,
			header.get(0));

		// the engine starts: the page reads by itself
		link.answerFor("0100", "4100BE3FA813");
		link.advance(4000L);
		assertTrue("the car answers again", ObdProt.isCarReady());
		assertFalse("so the page no longer says it is not ready",
			CodePage.header(new CodePage.Read().reading()).contains(
				CarNotReadyText.MESSAGE));
	}

	@Test
	public void aRefusedPageRequestEndsOnlyThatRequest()
	{
		// the car refuses the stored codes request with its own service
		link.answerFor("03", "7F0322");
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		link.advance(15000L);

		assertEquals("the page is still the service", ObdProt.OBD_SVC_READ_CODES,
			prot.getService());
		List<String> asked = new ArrayList<String>();
		for (String one : link.sent())
		{
			if (one.startsWith("0"))
			{
				asked.add(one);
			}
		}
		assertTrue("its other questions went on: " + asked, asked.contains("07"));
		assertTrue("both of them: " + asked, asked.contains("0A"));
	}
}
