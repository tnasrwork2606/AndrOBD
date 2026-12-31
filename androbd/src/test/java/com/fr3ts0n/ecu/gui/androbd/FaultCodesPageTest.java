/*
 * Yaris Monitor - the Fault Codes page is never blank
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.EcuCodeItem;
import com.fr3ts0n.ecu.ObdCodeItem;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His point 6 after b14: the Fault Codes page must never be blank. While the car is being
 * asked it says Reading..., and the answer replaces that line with the codes, with "No
 * trouble codes set", or with "The car did not answer".
 */
public class FaultCodesPageTest
{
	private ElmProt prot;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		/* his point 6 after b14: the waiting time of the car is no longer cleared by the
		   protocol's reset, so a test which starts a page does what the app does first -
		   he pressed connect */
		ObdProt.readiness().reset();
		prot = new ElmProt();
		prot.reset();
	}

	@After
	public void tearDown()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
	}

	/** @return the lines the page shows, in the order of the list */
	private List<String> lines()
	{
		List<String> out = new ArrayList<String>();
		for (Object one : ObdProt.tCodes.values())
		{
			if (one instanceof EcuCodeItem)
			{
				// the description column, which is the text the page writes
				out.add(String.valueOf(((EcuCodeItem) one).get(EcuCodeItem.FID_DESCRIPT)));
			}
		}
		return out;
	}

	@Test
	public void thePageSaysReadingWhileTheCarIsAsked()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		assertFalse("the page is not blank", ObdProt.tCodes.isEmpty());
		assertEquals("it says Reading...", "Reading...", lines().get(0));
	}

	@Test
	public void aCodeReplacesTheReadingLine()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		ObdProt.setAnswerAddress("7E8");
		prot.handleTelegram("43020133".toCharArray());

		List<String> shown = lines();
		assertFalse("the page is not blank", shown.isEmpty());
		assertFalse("and it no longer says Reading...", shown.contains("Reading..."));
	}

	@Test
	public void aCarWithNoCodesSaysSo()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		ObdProt.setAnswerAddress("7E8");
		prot.handleTelegram("4300".toCharArray());

		List<String> shown = lines();
		assertTrue("the page says there are no codes: " + shown,
			shown.contains("No trouble codes set"));
	}

	@Test
	public void thePageSaysTheCarIsNotReady()
	{
		ObdProt.readiness().reset();
		ObdProt.readiness().onMaskRefused(1_700_000_000_000L);
		prot.setService(ObdProt.OBD_SVC_READ_CODES);

		assertFalse("the page is not blank", ObdProt.tCodes.isEmpty());
		assertEquals("and it says why", "Car not ready. Start the engine",
			lines().get(0));
	}

	/**
	 * His point 6 after b14: the page says the car is not ready, and it reads by itself as
	 * soon as the car answers, without him leaving and opening the page again.
	 */
	@Test
	public void thePageReadsByItselfWhenTheCarBecomesReady()
	{
		ObdProt.readiness().reset();
		BenchLink.MutableClock clock = new BenchLink.MutableClock(1_700_000_000_000L);
		ObdProt.setClock(clock);
		ElmProt bench = new ElmProt();
		BenchLink link = new BenchLink(bench, clock);
		PollPlanner.setEnabled(true);
		try
		{
			bench.reset();
			link.answerWithHeaders(true);
			link.advance(20000L);
			bench.sendCommand(ElmProt.CMD.GETPROT, 0);
			link.advance(5000L);

			// the car refuses, so it is not ready
			link.answerFor("0100", "7F0122");
			bench.setService(ObdProt.OBD_SVC_DATA, true);
			link.advance(5000L);
			assertFalse("the car does not answer", ObdProt.isCarReady());

			// he opens the Fault Codes page while it is not ready
			bench.setService(ObdProt.OBD_SVC_READ_CODES);
			assertEquals("the page says why", "Car not ready. Start the engine",
				lines().get(0));

			// the engine starts and the car answers again
			link.answerFor("0100", "4100BE3FA813");
			bench.setService(ObdProt.OBD_SVC_DATA, true);
			link.advance(5000L);

			assertTrue("the car answers", ObdProt.isCarReady());
			assertFalse("the page no longer says it is not ready: " + lines(),
				lines().contains("Car not ready. Start the engine"));
			assertTrue("it says it is reading: " + lines(), lines().contains("Reading..."));
		}
		finally
		{
			PollPlanner.setEnabled(false);
			ObdProt.setClock(null);
		}
	}

	/**
	 * His E after b14: the Fault Codes page was empty for about nine seconds with no codes.
	 * Two computers answer that page, so the line is checked with both: Reading... first, and
	 * then the codes, or the line which says there are none.
	 */
	@Test
	public void twoComputersGiveThePageItsLineAndThenTheirCodes()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		assertEquals("the page says it is reading", "Reading...", lines().get(0));

		// both computers answer, and one of them has a code
		ObdProt.setAnswerAddress("7E8");
		prot.handleTelegram("43020133".toCharArray());
		ObdProt.setAnswerAddress("7E9");
		prot.handleTelegram("4300".toCharArray());

		List<String> shown = lines();
		assertFalse("the page is not blank", shown.isEmpty());
		assertFalse("and it no longer says it is reading: " + shown,
			shown.contains("Reading..."));
	}

	@Test
	public void twoComputersWithNoCodesSaySo()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		ObdProt.setAnswerAddress("7E8");
		prot.handleTelegram("4300".toCharArray());
		ObdProt.setAnswerAddress("7E9");
		prot.handleTelegram("4300".toCharArray());

		List<String> shown = lines();
		assertTrue("the page says there are no codes: " + shown,
			shown.contains("No trouble codes set"));
	}
}
