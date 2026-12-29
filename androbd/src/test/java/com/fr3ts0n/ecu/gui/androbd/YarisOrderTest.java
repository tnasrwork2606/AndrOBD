/*
 * Yaris Monitor - the Yaris request order, against b13 (his question 4a)
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His question 4a: prove that the Yaris asks for what b13 asked for, in the same
 * order. b13 on his Yaris sent: ATZ, ATE0, ATL0, ATS0, ATAT0, ATSP0, ATH1, 0100,
 * 0120, ATH0, then the live requests with no answer count and no filter command.
 */
public class YarisOrderTest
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

	@Test
	public void theYarisAsksForWhatB13AskedFor()
	{
		// the Yaris is a K-line car: the adapter reports an ISO 9141 connection
		link.answerProtocol("AUTO, ISO 9141-2");
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(10000L);

		List<String> sent = new ArrayList<String>();
		for (String one : link.sent())
		{
			// the answer count is a suffix on a live request, and it must not be here
			sent.add(one);
		}
		String[] b13 = {"ATZ", "ATE0", "ATL0", "ATS0", "ATAT0", "ATSP0", "ATH1", "0100", "0120",
			"ATH0"};
		for (int i = 0; i < b13.length; i++)
		{
			assertEquals("command " + (i + 1) + " of the Yaris setup, as b13 sent it: " + sent,
				b13[i], sent.get(i));
		}
		for (String one : sent)
		{
			assertEquals("no filter command on the Yaris: " + sent, false, one.startsWith("ATCRA"));
			assertEquals("no answer count on the Yaris: " + sent, false,
				one.length() > 4 && one.startsWith("01"));
		}
	}
}
