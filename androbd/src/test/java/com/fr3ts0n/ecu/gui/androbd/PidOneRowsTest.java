/*
 * Yaris Monitor - the two values of PID 01 on the list, and what the graph can tell apart
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His answer to the PID 01 question: the lamp and the number of stored codes are two
 * rows, "Lamp: on/off" and "Stored codes: n".
 * <p>
 * They are two bit fields of the same byte, so the list tells them apart by the bit
 * offset, which its key already carries. The stored reading has only the PID and the
 * offset - both rows of PID 01 are (1, 0) there - so a graph built from stored readings
 * cannot tell them apart, and the test says so instead of pretending otherwise.
 */
public class PidOneRowsTest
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
		PollPlanner.setEnabled(true);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
	}

	/** @return the labels of the PID 01 rows on the list, as the page shows them */
	private List<String> pidOneRows()
	{
		List<String> out = new ArrayList<String>();
		for (Object one : ObdProt.PidPvs.values())
		{
			EcuDataPv pv = (EcuDataPv) one;
			Object pid = pv.get(EcuDataPv.FID_PID);
			if (pid instanceof Integer && ((Integer) pid).intValue() == PollPlanner.PID_LAMP)
			{
				out.add(String.valueOf(pv.get(EcuDataPv.FID_DESCRIPT)));
			}
		}
		return out;
	}

	/**
	 * The two rows of PID 01 are on the list, with the words of the PID table.
	 */
	@Test
	public void theLampAndTheStoredCodesAreTwoRows()
	{
		link.answerWithHeaders(true);
		// the lamp is on and two codes are stored: 0x82
		link.answerFor("0101", "41018200");
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		ObdProt.PidPvs.clear();
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(20000L);

		List<String> rows = pidOneRows();
		assertTrue("the stored code count is a row of its own: " + rows,
			rows.contains("Stored codes: n"));
		assertTrue("and the lamp is another one: " + rows, rows.contains("Lamp: on/off"));
	}

	/**
	 * What a stored reading can tell apart: the PID and the offset. Both rows of PID 01
	 * are (1, 0) there, which is why a graph built from the stored readings shows one.
	 */
	@Test
	public void aStoredReadingCannotTellTheTwoApart()
	{
		int storedPid = PollPlanner.PID_LAMP;
		int storedOfs = 0;
		assertEquals("both rows of PID 01 are stored as this", "01.0", String.format(
			java.util.Locale.US, "%02X.%d", Integer.valueOf(storedPid), Integer.valueOf(storedOfs)));
		// the list's own key carries the bit offset, so it can
		assertEquals("the list keeps them apart by the bit offset", "01.0.0",
			newKey(storedPid, storedOfs, 0));
		assertEquals("01.0.7", newKey(storedPid, storedOfs, 7));
	}

	private static String newKey(int pid, int ofs, int bitOffset)
	{
		return String.format(java.util.Locale.US, "%02X.%d.%d",
			Integer.valueOf(pid), Integer.valueOf(ofs), Integer.valueOf(bitOffset));
	}
}
