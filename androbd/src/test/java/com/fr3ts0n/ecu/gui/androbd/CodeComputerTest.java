/*
 * Yaris Monitor - the fault codes of both computers, each row with its computer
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
 * His K5 review, item 10: the codes of both computers are listed, and every row says
 * which computer reported it. The address is the app's own, taken from the filter, so
 * the test never sets it itself.
 */
public class CodeComputerTest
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

	/** @return the code column of every row, as the page shows it */
	private List<String> rows()
	{
		List<String> out = new ArrayList<String>();
		for (Object one : ObdProt.tCodes.values())
		{
			out.add(CodeRow.codeText((EcuCodeItem) one));
		}
		return out;
	}

	@Test
	public void bothComputersCodesAreListedWithTheirComputer()
	{
		link.answerDetectionFromTwoComputers();
		// the engine reports P0133, the transmission reports P0171
		link.answerForComputer(0x7E8, "03", "43010133");
		link.answerForComputer(0x7E9, "03", "43010171");
		connectOnCan();
		ObdProt.tCodes.clear();
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		link.advance(200000L);

		List<String> rows = rows();
		assertTrue("address now " + ObdProt.getAnswerAddress()
			+ ", the engine's code, with the engine named: " + rows + " sent " + link.sent(),
			rows.contains("Engine P0133"));
		assertTrue("the other computer's code, with its address: " + rows + " sent " + link.sent(),
			rows.contains("7E9 P0171"));
	}

	@Test
	public void theSameCodeFromTwoComputersIsTwoRows()
	{
		link.answerDetectionFromTwoComputers();
		// both computers report P0300
		link.answerForComputer(0x7E8, "03", "43010300");
		link.answerForComputer(0x7E9, "03", "43010300");
		connectOnCan();
		ObdProt.tCodes.clear();
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		link.advance(200000L);

		List<String> rows = rows();
		assertTrue("the engine's row: " + rows + " sent " + link.sent(),
			rows.contains("Engine P0300"));
		assertTrue("and the other computer's row of the same code: " + rows + " sent " + link.sent(),
			rows.contains("7E9 P0300"));
	}
}
