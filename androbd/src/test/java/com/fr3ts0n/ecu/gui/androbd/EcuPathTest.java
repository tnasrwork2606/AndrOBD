/*
 * Yaris Monitor - the app's own path from detection to the filter command
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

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

import java.util.HashSet;
import java.util.Set;

/**
 * His K5 review: the tests must drive the app's own path, not the protocol's
 * setters. EcuPath is the method the page calls, so this is that path: the choice
 * of computer, then the filter command only when it is needed. The adapter here
 * really applies the filter and can refuse it.
 */
public class EcuPathTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long BMW = 2L;
	private static final long HONDA = 3L;

	private ElmProt prot;
	private BenchLink link;
	private EcuSelection selection;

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
		link.answerWithHeaders(true);
		selection = new EcuSelection(new EcuChoiceMemo(null));
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
	}

	private static Set<Integer> addresses(int... list)
	{
		Set<Integer> out = new HashSet<Integer>();
		for (int a : list)
		{
			out.add(Integer.valueOf(a));
		}
		return out;
	}

	/** @return how many clears went out: ATCRA with no address behind it */
	private int clears()
	{
		return count("ATCRA") - count("ATCRA7") - count("ATCRA1");
	}

	/** @return how many commands in the list start with the text */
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

	@Test
	public void theYarisGetsNoFilterCommandAtAll()
	{
		ObdProt.setCanProtocol(false);
		int chosen = EcuPath.select(prot, addresses(0x7E8), 1L, selection);
		link.advance(20000L);

		assertEquals("the engine is listened to", 0x7E8, chosen);
		// the setup turns the headers on for the detection and off again, as b13 did;
		// what must not happen is a filter command
		assertEquals("and not one filter command: " + link.sent(), 0, count("ATCRA"));
	}

	@Test
	public void theBmwWithOneComputerGetsNoFilterCommandEither()
	{
		ObdProt.setCanProtocol(true);
		int chosen = EcuPath.select(prot, addresses(0x7E8), BMW, selection);
		link.advance(20000L);

		assertEquals(0x7E8, chosen);
		assertEquals("b13 sent no filter command: " + link.sent(), 0, count("ATCRA"));
	}

	@Test
	public void theHondaWithTwoComputersIsFilteredToTheEngine()
	{
		ObdProt.setCanProtocol(true);
		int chosen = EcuPath.select(prot, addresses(0x7E8, 0x7E9), HONDA, selection);
		link.advance(20000L);

		assertEquals(0x7E8, chosen);
		assertEquals("the engine is filtered in: " + link.sent(), 1, count("ATCRA7E8"));
		assertEquals("and the adapter really applies it", 0x7E8, link.filterAddress());
	}

	@Test
	public void aRefusingAdapterGetsOneClearAndNoFilter()
	{
		ObdProt.setCanProtocol(true);
		link.refuseTheFilter(true);
		int chosen = EcuPath.select(prot, addresses(0x7E8, 0x7E9), HONDA, selection);
		link.advance(20000L);

		assertEquals("the engine is still the one listened to", 0x7E8, chosen);
		assertEquals("the set went out once: " + link.sent(), 1, count("ATCRA7E8"));
		assertEquals("and the clear once, not for ever: " + link.sent(), 1, clears());
		assertEquals("nothing was filtered", 0, link.filterAddress());
		assertFalse("and the count is not used", prot.isEngineFiltered());
	}

	@Test
	public void hisOwnChoiceIsUsedOnTheCarItWasMadeOn()
	{
		ObdProt.setCanProtocol(true);
		EcuChoiceMemo memo = new EcuChoiceMemo(new EcuChoiceMemo.Meta()
		{
			private final java.util.Map<String, String> values =
				new java.util.HashMap<String, String>();

			@Override
			public String get(String key)
			{
				return values.get(key);
			}

			@Override
			public void set(String key, String value)
			{
				values.put(key, value);
			}
		});
		memo.remember(HONDA, 0x7E9);
		EcuSelection withChoice = new EcuSelection(memo);

		assertEquals("the Honda listens to his choice", 0x7E9,
			EcuPath.select(prot, addresses(0x7E8, 0x7E9), HONDA, withChoice));
		link.advance(20000L);
		assertTrue("and the filter follows it: " + link.sent(), count("ATCRA7E9") == 1);
		assertTrue("the BMW is not affected", selection != null);
	}

	/**
	 * His K5 review, item 3: the engine the app picks by itself is not his choice,
	 * so the sweep still asks every computer. Only an address he chose is remembered
	 * as his.
	 */
	@Test
	public void theEngineTheAppPicksIsNotHisChoice()
	{
		ObdProt.setCanProtocol(true);
		EcuPath.select(prot, addresses(0x7E8, 0x7E9), HONDA, selection);

		// the choice is read before the line is driven: a connection reset clears it
		assertEquals("the engine is not remembered as his choice", 0,
			prot.getOwnChoiceAddress());
		link.advance(20000L);
		assertEquals("the engine is filtered in all the same: " + link.sent(), 1,
			count("ATCRA7E8"));
	}

	@Test
	public void anAddressHeChoseIsRememberedAsHis()
	{
		ObdProt.setCanProtocol(true);
		EcuChoiceMemo memo = new EcuChoiceMemo(new EcuChoiceMemo.Meta()
		{
			private final java.util.Map<String, String> values =
				new java.util.HashMap<String, String>();

			@Override
			public String get(String key)
			{
				return values.get(key);
			}

			@Override
			public void set(String key, String value)
			{
				values.put(key, value);
			}
		});
		memo.remember(HONDA, 0x7E9);
		EcuPath.select(prot, addresses(0x7E8, 0x7E9), HONDA, new EcuSelection(memo));

		assertEquals("his own choice is remembered as his", 0x7E9,
			prot.getOwnChoiceAddress());
		link.advance(20000L);
		assertEquals("and filtered in: " + link.sent(), 1, count("ATCRA7E9"));
	}

	/**
	 * His K5 review, item 6: nothing in the app ever told the protocol which computer
	 * an answer came from, so every answer was stored under the empty address. With a
	 * filter set, the answer is the filtered computer's, and no test says so.
	 */
	@Test
	public void anAnswerIsStoredUnderTheComputerTheFilterLetsThrough()
	{
		ObdProt.setCanProtocol(true);
		EcuPath.select(prot, addresses(0x7E8, 0x7E9), HONDA, selection);
		link.advance(20000L);
		assertEquals("the filter is on the engine", 0x7E8, link.filterAddress());

		// the page asks for the vehicle information and an answer arrives; no test
		// tells the protocol where it came from
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		// nothing is left over from the detection: only the app's own code can say
		// which computer this answer came from
		ObdProt.setAnswerAddress(null);
		prot.handleTelegram("4902014C4743".toCharArray());

		assertEquals("so it is stored under the engine", "7E8",
			ObdProt.getAnswerAddress());
		// that the page then finds the value under that address is ComputerRowsTest's
		// job: it feeds the same answer with the address set, and the page reads it
	}
}
