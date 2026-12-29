package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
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

	/** @return the position of the first command which starts with this prefix, -1 */
	private int firstStartingWith(String prefix)
	{
		java.util.List<String> sent = link.sent();
		for (int i = 0; i < sent.size(); i++)
		{
			if (sent.get(i).trim().toUpperCase(java.util.Locale.US).startsWith(prefix))
			{
				return i;
			}
		}
		return -1;
	}

	@Test
	public void theGroupGoesOutAfterTheFiltersOk()
	{
		link.answerDetectionFromTwoComputers();
		connectOnCan();
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(5000L);
		int filter = link.sent().indexOf("ATCRA7E8");
		int request = firstStartingWith("09");
		assertTrue("the filter went out: " + link.sent(), filter >= 0);
		assertTrue("and the vehicle info request follows it: " + link.sent(),
			request > filter);
	}

	@Test
	public void noGroupRequestWithoutTheFiltersOk()
	{
		link.answerDetectionFromTwoComputers();
		// the adapter never says OK to the filter
		link.noDataFor("ATCRA7E8");
		connectOnCan();
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(5000L);
		assertEquals("no vehicle info request goes out before the filter is accepted: "
			+ link.sent(), -1, firstStartingWith("09"));
	}

	@Test
	public void hisOwnChoiceWinsOverTheSweep()
	{
		link.answerDetectionFromTwoComputers();
		link.answerFor("0900", "49000800000000");
		link.answerFor("0904", "49040141424344");
		// he chose the second computer before the connection was made
		prot.setEcuAddress(0x7E9);
		connectOnCan();
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(8000L);
		// his choice is the computer the group asks: the filter goes to it, and the
		// group's question follows it
		int chosen = link.sent().indexOf("ATCRA7E9");
		assertTrue("the filter goes to the computer he chose: " + link.sent(), chosen >= 0);
		assertTrue("and the group's question follows it: " + link.sent(),
			firstStartingWith("09") > chosen);
	}

	@Test
	public void theSecondComputerGetsTheSameQuestions()
	{
		link.answerDetectionFromTwoComputers();
		// a car with one vehicle info PID: 0900 announces PID 04 and nothing more,
		// 0904 answers with a calibration ID, so the group runs and then wraps
		link.answerFor("0900", "490010000000");
		link.answerFor("0904", "4904014C4743");
		connectOnCan();
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(40000L);
		assertTrue("the filter moves to the second computer: " + link.sent(),
			sent("ATCRA7E9"));
	}

	@Test
	public void hisChoiceGoesOutAtOnce()
	{
		link.answerDetectionFromTwoComputers();
		connectOnCan();
		// he picks a computer on the page: the filter command must leave the queue at
		// once, not wait for some other answer to flush it
		prot.setEcuAddress(0x7E9);
		assertTrue("the filter of the chosen computer went out: " + link.sent(),
			sent("ATCRA7E9"));
	}

	/**
	 * His K5 review, blocker 1: the clear command and the set command are the same
	 * text, so a "?" to the clear used to be read as a refused set and the clear was
	 * sent again and again. It is sent once, and the connection goes on without a
	 * filter.
	 */
	@Test
	public void aRefusedClearIsSentOnceAndNotTakenForARefusedSet()
	{
		link.answerDetectionFromTwoComputers();
		link.questionFor("ATCRA");
		connectOnCan();

		prot.setEcuAddress(0);
		link.advance(20000L);

		int clears = 0;
		for (String command : link.sent())
		{
			if ("ATCRA".equals(command))
			{
				clears++;
			}
		}
		assertEquals("the clear is sent once, not for ever: " + link.sent(), 1, clears);
	}

	/**
	 * His K5 review, item 4: the second computer got one vehicle info PID, because
	 * the list the first computer answered was kept and the run continued in it
	 * instead of starting again. Each computer is asked the whole list, from the
	 * question which tells what it supports.
	 */
	@Test
	public void theSecondComputerIsAskedTheWholeListAgain()
	{
		link.answerDetectionFromTwoComputers();
		// the engine announces two vehicle info PIDs, the transmission one
		link.answerForComputer(0x7E8, "0900", "490014000000");
		link.answerForComputer(0x7E9, "0900", "490004000000");
		link.answerForComputer(0x7E8, "0904", "4904014C4743");
		link.answerForComputer(0x7E9, "0906", "49060141424344");
		connectOnCan();
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(60000L);

		java.util.List<String> commands = link.sent();
		int moved = commands.indexOf("ATCRA7E9");
		assertTrue("the filter moves to the second computer: " + commands, moved >= 0);
		int asked = -1;
		for (int i = moved + 1; i < commands.size(); i++)
		{
			if ("0900".equals(commands.get(i)))
			{
				asked = i;
				break;
			}
		}
		assertTrue("the second computer is asked what it supports, not what was left of "
			+ "the first computer's list: " + commands, asked > moved);
	}
}
