/*
 * Yaris Monitor - a page's NO DATA does not start a protocol search on CAN
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * His point 2 after b14: after NO DATA for 0902 from the second computer the app sent ATSP0,
 * twice in each sweep, and a real adapter searches the protocol again after it, which makes the
 * page slow. On CAN, once this connection has given a good answer, one NO DATA in a page sweep
 * must not start that search. The Yaris is a K-line car and keeps the command.
 */
public class ProtocolSearchTest
{
	private static final long START = 1_700_000_000_000L;
	private static final String ENGINE = "JTDBR32E720123456";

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

	private static String hex(String text)
	{
		StringBuilder out = new StringBuilder();
		for (char c : text.toCharArray())
		{
			out.append(String.format(java.util.Locale.US, "%02X", Integer.valueOf(c)));
		}
		return out.toString();
	}

	/** @return how many times the app asked the adapter to set the protocol */
	private int protocolCommands()
	{
		int count = 0;
		List<String> sent = link.sent();
		for (String one : sent)
		{
			if (one.toUpperCase(java.util.Locale.US).startsWith("ATSP"))
			{
				count++;
			}
		}
		return count;
	}

	/** a sweep of the vehicle info page with a second computer which has no VIN */
	private void oneSweep(String protocol)
	{
		link.answerDetectionFromTwoComputers();
		if (protocol != null)
		{
			link.answerProtocol(protocol);
		}
		link.answerFor("0900", "490050000000");
		link.answerForComputer(0x7E8, "0902", "490201" + hex(ENGINE));
		link.answerForComputer(0x7E9, "0900", "490050000000");
		link.answerForComputer(0x7E9, "0904", "490401" + hex("37805RN0K930"));
		link.answerForComputer(0x7E9, "0902", "NO DATA");
		link.answerWithHeaders(true);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(25000L);
	}

	@Test
	public void canWithAGoodAnswerDoesNotSearchTheProtocolAgain()
	{
		oneSweep(null);
		assertTrue("the bus is CAN: " + prot.getAdapterProtocol(),
			ObdProt.isCanProtocol());
		assertTrue("the sweep asked both computers: " + link.sent(),
			link.sent().toString().contains("ATCRA7E9"));
		assertEquals("no protocol search inside the sweep: " + link.sent(), 0,
			protocolCommands() - setupProtocolCommands());
	}

	/** the protocol commands of the connection's own setup, which are not the page's */
	private int setupProtocolCommands()
	{
		return 1;
	}

	/**
	 * The Yaris is a K-line car, and this change does not touch it. The sweep of a K-line car
	 * is recorded here as it is: no filter command, and only the connection's own protocol
	 * command. If a later change reaches the K-line path, this list says so.
	 */
	@Test
	public void theKLineSweepIsUnchanged()
	{
		oneSweep("AUTO, ISO 9141-2");
		assertTrue("the Yaris is a K-line car here: " + prot.getAdapterProtocol(),
			!ObdProt.isCanProtocol());
		List<String> sent = link.sent();
		assertTrue("a K-line car gets no filter command: " + sent,
			!sent.toString().contains("ATCRA"));
		assertEquals("and only the connection's own protocol command: " + sent, 1,
			protocolCommands());
		assertTrue("while the page still asks its questions: " + sent,
			sent.toString().contains("0902"));
	}
}
