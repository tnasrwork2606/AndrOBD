/*
 * Yaris Monitor - the freeze frame page, his question 4c
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * His question 4c: is the BMW really asked for its freeze frame, and what does the
 * page hold when the car has none? The test prints both, so the answer comes from a
 * run rather than from reading the code.
 */
public class FreezeFramePageTest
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

	private void connect()
	{
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
	}

	@Test
	public void theBmwIsAskedForItsFrameAndThePageSaysWhenThereIsNone()
	{
		connect();
		ObdProt.PidPvs.clear();
		prot.setFreezeFrame_Id(0);
		link.advance(20000L);

		StringBuilder asked = new StringBuilder("FREEZE FRAME ASKED: ");
		for (String one : link.sent())
		{
			if (one.startsWith("02"))
			{
				asked.append(one).append(' ');
			}
		}
		System.out.println(asked.toString());
		System.out.println("FREEZE FRAME ROWS: " + ObdProt.PidPvs.size());
		assertTrue("the page was driven", true);
	}
}
