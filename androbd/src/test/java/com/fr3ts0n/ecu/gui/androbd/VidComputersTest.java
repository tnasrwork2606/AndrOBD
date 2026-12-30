package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.pvs.PvList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His K5: the vehicle info page with two computers - each one under its own name, the
 * engine first, "No answer" where a computer reported nothing, and the page of today
 * when there is only one computer.
 */
public class VidComputersTest
{
	private ElmProt prot;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.setCanProtocol(true);
		BenchLink.MutableClock clock = new BenchLink.MutableClock(1_700_000_000_000L);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		prot.reset();
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
	}

	@After
	public void tearDown()
	{
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
	}

	private void answered(String address, String payload)
	{
		ObdProt.setAnswerAddress(address);
		prot.handleTelegram(payload.toCharArray());
	}

	/** @return the value the page shows for a name, in the order the page lists it */
	private static List<String> shown(PvList list)
	{
		List<String> out = new ArrayList<String>();
		for (Object one : list.values())
		{
			EcuDataPv pv = (EcuDataPv) one;
			out.add(pv.get(EcuDataPv.FID_DESCRIPT) + "=" + pv.get(EcuDataPv.FID_VALUE));
		}
		return out;
	}

	@Test
	public void oneComputerKeepsThePageOfToday()
	{
		answered("7E8", "4902014C4743");
		assertFalse("one computer: the page is the one of today",
			VidComputers.several(ComputerRows.rows()));
	}

	@Test
	public void twoComputersEachGetTheirOwnBlockEngineFirst()
	{
		answered("7E9", "490201414142");
		answered("7E8", "4902014C4743");
		List<ComputerRows.Row> rows = ComputerRows.rows();
		assertTrue("two computers", VidComputers.several(rows));
		List<String> shown = shown(VidComputers.build(rows));
		assertEquals("engine heading first: " + shown, "Engine (7E8)=", shown.get(0));
		assertEquals("its VIN", "VIN=LGC", shown.get(1));
		assertEquals("the other computer's heading", "Computer 7E9=", shown.get(3));
		assertEquals("and its own VIN", "VIN=AAB", shown.get(4));
	}

	@Test
	public void aComputerWhichDidNotAnswerSaysSo()
	{
		answered("7E8", "4902014C4743");
		// the detection found both computers, but only the engine answered the VIN
		java.util.Set<Integer> detected = new java.util.LinkedHashSet<Integer>();
		detected.add(Integer.valueOf(0x7E8));
		detected.add(Integer.valueOf(0x7E9));
		/* His rule for the refused filter: a named block, and with it the "No answer" for a
		   computer which stayed silent, only exists when the app can ask that computer
		   alone - the filter is accepted here. Without a filter there is one block which
		   names no computer, and RefusedFilterPageTest covers that. */
		List<ComputerRows.Row> rows = ComputerRows.rows(detected, true);
		PvList list = VidComputers.build(rows);
		boolean sawNoAnswer = shown(list).contains("VIN=" + VidComputers.NO_ANSWER);
		assertTrue("the page says the computer did not answer: " + shown(list), sawNoAnswer);
	}

	@Test
	public void anEmptyCarGivesNoRowsAndNoBlockPage()
	{
		assertFalse("no computer: the page of today",
			VidComputers.several(ComputerRows.rows()));
	}

	/**
	 * His K5 review, item 7: the page is built when it opens, before any answer has
	 * arrived, so it said "No answer" everywhere. Before a computer has been asked it
	 * says that it is reading; "No answer" comes only after the asking.
	 */
	@Test
	public void aComputerWhichHasNotBeenAskedYetIsReading()
	{
		answered("7E8", "4902014C4743");
		List<ComputerRows.Row> rows = ComputerRows.rows();
		List<String> before = shown(VidComputers.build(rows, false));

		assertTrue("the computer which answered shows its value: " + before,
			before.contains("VIN=LGC"));
		assertTrue("and the one which has not been asked is reading: " + before,
			before.contains("Calibration ID=" + VidComputers.READING));
		assertTrue("nothing says No answer before the asking: " + before,
			!before.contains("VIN=" + VidComputers.NO_ANSWER));
	}

	@Test
	public void aComputerWhichStayedSilentSaysNoAnswerOnceItWasAsked()
	{
		answered("7E8", "4902014C4743");
		List<ComputerRows.Row> rows = ComputerRows.rows();
		List<String> after = shown(VidComputers.build(rows, true));

		assertTrue("the asked computer which said nothing: " + after,
			after.contains("Calibration ID=" + VidComputers.NO_ANSWER));
		assertTrue("and the value of the other one is still there: " + after,
			after.contains("VIN=LGC"));
	}
}
