package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * His K5: two computers on the CAN bus are told apart with the receive filter, not
 * with headers. The filter goes to the engine, the other computer is not heard, and
 * only then may the counted live request be used.
 */
public class FilterTest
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

	/** the setup runs through and the adapter says it is on CAN */
	private void connectOnCan()
	{
		// the detection asks for the headers, so the adapter answers with the address
		// of the computer in front of each line
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		// the filter which follows the protocol answer is the next command on the line
		link.advance(5000L);
	}

	private boolean sent(String command)
	{
		for (String one : link.sent())
		{
			if (command.equalsIgnoreCase(one.trim()))
			{
				return true;
			}
		}
		return false;
	}

	private boolean sentAnyFilter()
	{
		for (String one : link.sent())
		{
			if (one.trim().toUpperCase(java.util.Locale.US).startsWith("ATCRA"))
			{
				return true;
			}
		}
		return false;
	}

	@Test
	public void twoComputersTheFilterGoesToTheEngine()
	{
		link.answerDetectionFromTwoComputers();
		connectOnCan();
		assertTrue("the filter is set to the engine computer, seen: " + link.sent()
			+ " filtered=" + prot.isEngineFiltered() + " sent=" + sent("ATCRA7E8"),
			sent("ATCRA7E8"));
	}

	@Test
	public void oneComputerNoFilterAtAll()
	{
		connectOnCan();
		assertFalse("no filter command on a car with one computer: " + link.sent(),
			sentAnyFilter());
	}

	@Test
	public void withTheFilterTheCountedRequestIsUsed()
	{
		link.answerDetectionFromTwoComputers();
		connectOnCan();
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(5000L);
		assertTrue("the counted live request is used again: " + link.sent(),
			sent("010C1"));
	}

	@Test
	public void anAdapterWhichRefusesTheFilterIsNotForced()
	{
		link.answerDetectionFromTwoComputers();
		link.questionFor("ATCRA7E8");
		connectOnCan();
		assertTrue("the filter is cleared again: " + link.sent(), sent("ATCRA"));
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(5000L);
		assertFalse("and the count is not used, both computers answer: " + link.sent(),
			sent("010C1"));
	}

	@Test
	public void theCountWaitsForTheAdaptersOk()
	{
		link.answerDetectionFromTwoComputers();
		// the adapter does not answer OK to the filter, so nothing is hidden yet
		link.noDataFor("ATCRA7E8");
		connectOnCan();
		assertFalse("the filter is not in place", prot.isEngineFiltered());
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(5000L);
		assertFalse("so the counted request is not used: " + link.sent(),
			sent("010C1"));
	}
}
