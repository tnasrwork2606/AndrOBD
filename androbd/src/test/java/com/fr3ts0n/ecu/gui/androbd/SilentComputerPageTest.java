/*
 * Yaris Monitor - a computer which stayed silent keeps "No answer" on the page
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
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
 * His point after b14: "Reading..." can come back. The second computer never answers 0902 and
 * the page says "No answer", then the live data starts again and the same row says
 * "Reading...", because the page had one flag for the whole page.
 * <p>
 * The page is rebuilt here the way the app rebuilds it every check while it is on screen, with
 * the same question per computer, so the test reads what he would see.
 */
public class SilentComputerPageTest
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

	/** the page as the app builds it while it is on screen */
	private String pageText()
	{
		PvList list = VidComputers.build(ComputerRows.rows(prot.getEcuAddresses()),
			new VidComputers.Asked()
			{
				@Override
				public boolean was(String address)
				{
					return prot.hasPageValuesRead() || prot.hasPageComputerBeenAsked(address);
				}
			});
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
	public void aSilentComputerKeepsNoAnswerWhenTheLiveDataStarts()
	{
		link.answerDetectionFromTwoComputers();
		link.answerFor("0900", "490050000000");
		link.answerForComputer(0x7E8, "0902", "490201" + hex(ENGINE));
		// the second computer answers the supported PIDs and the calibration ID, and
		// never answers the VIN
		link.answerForComputer(0x7E9, "0900", "490050000000");
		link.answerForComputer(0x7E9, "0904", "490401" + hex("37805RN0K930"));
		link.answerForComputer(0x7E9, "0902", "NO DATA");
		link.answerWithHeaders(true);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);

		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(25000L);
		String reading = pageText();
		assertTrue("the engine's VIN is on the page: " + reading, reading.contains(ENGINE));
		assertTrue("the second computer was asked and gave no answer: " + reading,
			reading.contains("Computer 7E9=\nVIN=No answer"));

		// the page is still on screen and the live data starts, as it does when the
		// sweep is done: the same rebuild the app makes every check
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(3000L);
		String after = pageText();
		assertTrue("the silent computer still says No answer: " + after,
			after.contains("Computer 7E9=\nVIN=No answer"));
		assertFalse("and not Reading... again: " + after,
			after.contains("Computer 7E9=\nVIN=Reading..."));
	}
}
