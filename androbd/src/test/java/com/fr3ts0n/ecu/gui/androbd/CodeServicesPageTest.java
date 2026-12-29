/*
 * Yaris Monitor - every code service of every computer on the Fault Codes page
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.EcuCodeItem;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His review of 1383992a, point 5: on the second computer the Fault Codes page asked
 * only 03. The pending codes (07) and the permanent codes (0A) of that computer were
 * never asked, so its pending and permanent codes could not appear on the page.
 * <p>
 * The test reads the page: every row is the line the page shows for a code, with the
 * computer, the code and what kind of code it is.
 */
public class CodeServicesPageTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		BenchLink.MutableClock clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		prot.reset();
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
	}

	private void connectOnCan()
	{
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
	}

	/** @return every row of the page, as the page writes it */
	private List<String> page()
	{
		List<String> out = new ArrayList<String>();
		for (Object one : ObdProt.tCodes.values())
		{
			out.add(CodePage.codeLine((EcuCodeItem) one));
		}
		return out;
	}

	/**
	 * His point 6: "No trouble codes set" must not stand beside a real code. The second
	 * computer has none, and its empty answer used to put that line on the page next to
	 * the engine's real code.
	 */
	@Test
	public void noTroubleCodesSetIsNotShownBesideARealCode()
	{
		link.answerDetectionFromTwoComputers();
		link.answerForComputer(0x7E8, "03", "43010133");
		link.answerForComputer(0x7E9, "03", "4300");
		connectOnCan();
		ObdProt.tCodes.clear();
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		link.advance(200000L);

		String page = page().toString();
		assertTrue("the engine's real code is on the page: " + page, page.contains("Engine P0133"));
		assertTrue("and the line which says there are none is not: " + page,
			!page.contains(CodePage.NO_CODES));
	}

	/**
	 * The second computer has no stored code, one pending code and one permanent code.
	 * Before the change only 03 was asked of it, so its two other codes were missing.
	 */
	@Test
	public void theSecondComputerIsAskedAllThreeCodeServices()
	{
		link.answerDetectionFromTwoComputers();
		// the engine has one stored code
		link.answerForComputer(0x7E8, "03", "43010133");
		// the other computer has none stored, one pending and one permanent
		link.answerForComputer(0x7E9, "03", "4300");
		link.answerForComputer(0x7E9, "07", "47010171");
		link.answerForComputer(0x7E9, "0A", "4A010420");
		connectOnCan();
		ObdProt.tCodes.clear();
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		link.advance(200000L);

		List<String> page = page();
		assertTrue("the engine's stored code is on the page: " + page + " sent " + link.sent(),
			page.toString().contains("Engine P0133 (stored)"));
		assertTrue("the second computer's pending code is on the page: " + page
			+ " sent " + link.sent(), page.toString().contains("7E9 P0171 (pending)"));
		assertTrue("and its permanent code is on the page too: " + page
			+ " sent " + link.sent(), page.toString().contains("7E9 P0420 (permanent)"));
	}
}
