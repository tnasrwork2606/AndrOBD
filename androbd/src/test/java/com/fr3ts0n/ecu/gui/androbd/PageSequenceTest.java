/*
 * Yaris Monitor - the whole page path on the bench, for each car and each adapter
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
 * His K5 review: the whole page path, the way the phone drives it - the setup, the
 * live data, the vehicle info twice, the fault codes, and back to the live data -
 * for each car and for an adapter which accepts the filter and one which refuses it.
 * No test here sets the answer address itself: the address is the app's own.
 */
public class PageSequenceTest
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

	/** @return the codes the page lists, as the code column shows them */
	private List<String> codeRows()
	{
		List<String> out = new ArrayList<String>();
		for (Object one : ObdProt.tCodes.values())
		{
			out.add(CodeRow.codeText((EcuCodeItem) one));
		}
		return out;
	}

	/** @return only the filter commands of the list, for a short failure message */
	private String filtersOf()
	{
		List<String> out = new ArrayList<String>();
		for (String one : link.sent())
		{
			if (one.startsWith("ATCRA"))
			{
				out.add(one);
			}
		}
		return out.toString();
	}

	private int count(String prefix)
	{
		int found = 0;
		for (String command : link.sent())
		{
			if (command.startsWith(prefix))
			{
				found++;
			}
		}
		return found;
	}

	/**
	 * @param twoComputers true for a car whose bus carries the engine and a second
	 *                     computer, false for a car with the engine alone
	 * @param refuseFilter true for an adapter which answers "?" to the filter
	 */
	private void runThePages(boolean twoComputers, boolean refuseFilter)
	{
		runThePages(twoComputers, refuseFilter, 0x7E8, 0x7E9);
	}

	/**
	 * @param engine the engine computer's address on this bus
	 * @param other the second computer's address on this bus
	 */
	private void runThePages(boolean twoComputers, boolean refuseFilter, int engine, int other)
	{
		if (twoComputers)
		{
			if (engine > 0x7FF)
			{
				// his point 3: his Honda is 29 bit, engine at 18DAF110
				link.answerDetectionFromTwoComputers(
					String.format("%08X", Integer.valueOf(engine)),
					String.format("%08X", Integer.valueOf(other)));
			}
			else
			{
				link.answerDetectionFromTwoComputers();
			}
			if (refuseFilter)
			{
				// a filterless adapter cannot tell the computers apart: the answers
				// come in the order the app asks them
				link.answerInOrder("03", "43010133", "43010171");
				link.answerInOrder("0900", "490014000000", "490004000000");
				link.answerInOrder("0904", "4904014C4743");
				link.answerInOrder("0906", "49060141424344");
			}
			else
			{
				link.answerForComputer(engine, "03", "43010133");
				link.answerForComputer(other, "03", "43010171");
				link.answerForComputer(engine, "0900", "490014000000");
				link.answerForComputer(other, "0900", "490004000000");
				link.answerForComputer(engine, "0904", "4904014C4743");
				link.answerForComputer(other, "0906", "49060141424344");
			}
		}
		else
		{
			link.answerFor("03", "43010133");
			link.answerFor("0900", "490014000000");
			link.answerFor("0904", "4904014C4743");
		}
		link.refuseTheFilter(refuseFilter);

		// the setup, as the app runs it when the adapter is plugged in
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);

		// the live data
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(20000L);

		// the vehicle info, twice, the way he opens the page again
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(60000L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(20000L);
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(60000L);

		// the fault codes
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(20000L);
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		link.advance(60000L);

		List<String> codes = codeRows();
		assertFalse("the fault code page lists a code: " + codes + " sent " + link.sent(),
			codes.isEmpty());

		// and back to the live data
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(20000L);
	}

	@Test
	public void theYarisWithAnAdapterWhichAcceptsTheFilter()
	{
		runThePages(false, false);
		assertEquals("one computer: no filter command at all: " + filtersOf(),
			0, count("ATCRA"));
	}

	@Test
	public void theYarisWithAnAdapterWhichRefusesTheFilter()
	{
		runThePages(false, true);
		assertEquals("one computer: still no filter command: " + filtersOf(),
			0, count("ATCRA"));
	}

	@Test
	public void theBmwWithAnAdapterWhichAcceptsTheFilter()
	{
		runThePages(false, false);
		assertEquals("one computer: no filter command at all: " + filtersOf(),
			0, count("ATCRA"));
	}

	@Test
	public void theBmwWithAnAdapterWhichRefusesTheFilter()
	{
		runThePages(false, true);
		assertEquals("one computer: still no filter command: " + filtersOf(),
			0, count("ATCRA"));
	}

	@Test
	public void theHondaWithAnAdapterWhichAcceptsTheFilter()
	{
		runThePages(true, false);
		assertTrue("two computers: the filter is set: " + link.sent(), count("ATCRA") > 0);
		assertEquals("and it ends on the engine: " + link.sent(), 0x7E8, link.filterAddress());
	}

	@Test
	public void theHondaOn29BitWithAnAdapterWhichAcceptsTheFilter()
	{
		runThePages(true, false, 0x18DAF110, 0x18DAF11D);
		assertTrue("the filter goes to the engine of the 29 bit bus: " + filtersOf(),
			filtersOf().contains("ATCRA18DAF110"));
		assertEquals("and it ends there: " + filtersOf(), 0x18DAF110, link.filterAddress());
	}

	@Test
	public void theHondaOn29BitWithAnAdapterWhichRefusesTheFilter()
	{
		runThePages(true, true, 0x18DAF110, 0x18DAF11D);
		assertEquals("a refused filter leaves the adapter unfiltered: " + filtersOf(),
			0, link.filterAddress());
	}

	@Test
	public void theHondaWithAnAdapterWhichRefusesTheFilter()
	{
		runThePages(true, true);
		assertEquals("a refused filter leaves the adapter unfiltered: " + link.sent(),
			0, link.filterAddress());
	}
}
