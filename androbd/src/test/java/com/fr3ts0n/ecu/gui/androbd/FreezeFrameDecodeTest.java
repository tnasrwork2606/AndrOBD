/*
 * Yaris Monitor - a frame answer carries its frame number, and its values decode
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * His fix after 0d802bba: a freeze frame answer is 42 PID FRAME DATA. This keeps one
 * test for the decoding of frame 0 on its own, with the rpm and the speed as the page
 * shows them, and one for an answer of another frame, which has no place on the page.
 */
public class FreezeFrameDecodeTest
{
	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		clock = new BenchLink.MutableClock(1_700_000_000_000L);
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
	}

	/** @return the value the page holds for a PID, or null when it has no row for it */
	private String valueOf(int pid)
	{
		for (Object one : ObdProt.PidPvs.values())
		{
			EcuDataPv pv = (EcuDataPv) one;
			Object id = pv.get(EcuDataPv.FID_PID);
			if (id instanceof Integer && ((Integer) id).intValue() == pid)
			{
				return String.valueOf(pv.get(EcuDataPv.FID_VALUE));
			}
		}
		return null;
	}

	@Test
	public void theValuesOfFrameZeroAreTheOnesTheCarSent()
	{
		link.answerFor("020000", "42000000180000");
		link.answerFor("020C00", "420C001AF8");
		link.answerFor("020D00", "420D000FA0");
		ObdProt.PidPvs.clear();
		prot.setFreezeFrame_Id(0);
		link.advance(5000L);

		assertEquals("the frame's rpm, as the page shows it", "1726.0", valueOf(0x0C));
		assertEquals("and the frame's speed", "15.0", valueOf(0x0D));
	}

	@Test
	public void anAnswerOfAnotherFrameDoesNotGoOnThePage()
	{
		// the car answers frame 1 while the page is reading frame 0
		link.answerFor("020000", "42000000180000");
		link.answerFor("020C00", "420C012EE0");
		link.answerFor("020D00", "420D011F40");
		ObdProt.PidPvs.clear();
		prot.setFreezeFrame_Id(0);
		link.advance(5000L);

		assertNotEquals("the answer of another frame is not on the page", "3000.0",
			valueOf(0x0C));
		assertNotEquals("neither its speed", "31.0", valueOf(0x0D));
	}
}
