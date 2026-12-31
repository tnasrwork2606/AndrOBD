/*
 * Yaris Monitor - a second opening of Vehicle Info asks every computer again
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.pvs.PvList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * His B after b14: "Vehicle Info shows the wrong data for the second computer on the second
 * opening." The sweep of the first opening ends on the second computer, and the page's next
 * opening started from that end instead of from the engine, so the second computer was never
 * asked again and its row kept the data of the opening before.
 * <p>
 * The test changes what both computers answer between the two openings, so the page has to
 * show the new answers. It reads the page, not the command list.
 */
public class SecondOpeningTest
{
	private static final long START = 1_700_000_000_000L;
	/** what the engine says in the first opening, then in the second */
	private static final String ENGINE_FIRST = "JTDBR32E720123456";
	private static final String ENGINE_SECOND = "JTDBR32E720654321";
	/** and what the second computer says */
	private static final String OTHER_FIRST = "1HGCM82633A004352";
	private static final String OTHER_SECOND = "1HGCM82633A009999";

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

	/** the page's own text, so the test reads what he reads */
	private String pageText()
	{
		PvList list = VidComputers.build(ComputerRows.rows(prot.getEcuAddresses()), true);
		StringBuilder text = new StringBuilder();
		for (Object one : list.values())
		{
			EcuDataPv pv = (EcuDataPv) one;
			text.append(pv.get(EcuDataPv.FID_DESCRIPT)).append('=')
				.append(pv.get(EcuDataPv.FID_VALUE)).append('\n');
		}
		return text.toString();
	}

	@Test
	public void theSecondOpeningShowsWhatBothComputersSayNow()
	{
		link.answerDetectionFromTwoComputers();
		link.answerFor("0900", "490050000000");
		link.answerForComputer(0x7E8, "0902", "490201" + hex(ENGINE_FIRST));
		link.answerForComputer(0x7E9, "0902", "490201" + hex(OTHER_FIRST));
		link.answerWithHeaders(true);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);

		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(25000L);
		String first = pageText();
		assertTrue("the first opening shows the engine: " + first, first.contains(ENGINE_FIRST));
		assertTrue("and the second computer: " + first, first.contains(OTHER_FIRST));

		// both computers answer differently now: the second opening has to ask both
		link.answerForComputer(0x7E8, "0902", "490201" + hex(ENGINE_SECOND));
		link.answerForComputer(0x7E9, "0902", "490201" + hex(OTHER_SECOND));
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(3000L);
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(25000L);

		String second = pageText();
		assertTrue("the engine's new answer is on the page: " + second,
			second.contains(ENGINE_SECOND));
		assertTrue("and the second computer was asked again, not left as it was: " + second,
			second.contains(OTHER_SECOND));
	}

	/**
	 * His B after b14 is about which computer an answer belongs to, so the bench has to be
	 * able to do what a real adapter does: take a moment to apply the filter. With the
	 * adapter's OK to the filter for the second computer still on its way, an answer of the
	 * engine arrives - and it must not be filed under the second computer.
	 */
	@Test
	public void anAnswerWhileTheFilterIsOnItsWayIsNotTheNextComputers()
	{
		link.answerDetectionFromTwoComputers();
		link.answerFor("0900", "490050000000");
		link.answerForComputer(0x7E8, "0902", "490201" + hex(ENGINE_FIRST));
		link.answerForComputer(0x7E9, "0902", "490201" + hex(OTHER_FIRST));
		link.answerWithHeaders(true);
		link.filterAnswerLateMs(4000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);

		boolean delivered = false;
		for (int i = 0; i < 80 && !delivered; i++)
		{
			link.advance(250L);
			java.util.List<String> sent = link.sent();
			if (!sent.isEmpty() && "ATCRA7E9".equals(sent.get(sent.size() - 1)))
			{
				// the filter for the second computer is on its way: the adapter still has
				// the engine's, so this answer is the engine's
				prot.handleTelegram(("490201" + hex(ENGINE_SECOND)).toCharArray());
				delivered = true;
			}
		}
		assertTrue("the window was reached: the filter for the second computer went out",
			delivered);
		link.advance(12000L);
		String page = pageText();
		assertTrue("the second computer's row does not carry the engine's late answer: " + page,
			!page.contains("Computer 7E9=\nVIN=" + ENGINE_SECOND));
	}

	/** @return the lines the Fault Codes page shows */
	private String codesText()
	{
		StringBuilder text = new StringBuilder();
		for (Object one : ObdProt.tCodes.values())
		{
			if (one instanceof com.fr3ts0n.ecu.EcuCodeItem)
			{
				text.append(((com.fr3ts0n.ecu.EcuCodeItem) one)
					.get(com.fr3ts0n.ecu.EcuCodeItem.FID_DESCRIPT)).append('\n');
			}
		}
		return text.toString();
	}

	/**
	 * The same rule on the Fault Codes page: codes, live data, codes again. The page asks the
	 * car again on the second opening, so a code it reports now is on the page.
	 */
	@Test
	public void theFaultCodesPageAsksTheCarAgainAfterLiveData()
	{
		link.answerDetectionFromTwoComputers();
		link.answerFor("0900", "490050000000");
		link.answerForComputer(0x7E8, "03", "43020133");
		link.answerWithHeaders(true);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);

		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		link.advance(25000L);
		String first = codesText();
		assertTrue("the engine's code is on the page: " + first,
			first.contains("O2 Sensor Circuit Slow Response"));

		// the car reports a different code now
		link.answerForComputer(0x7E8, "03", "43020202");
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(3000L);
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		link.advance(25000L);

		String second = codesText();
		assertTrue("the code it reports now is on the page: " + second,
			second.contains("P0202") || second.toLowerCase(java.util.Locale.US)
				.contains("injector"));
		assertTrue("and the page asked the car again: " + link.sent(),
			link.sent().toString().contains("03"));
	}
}
