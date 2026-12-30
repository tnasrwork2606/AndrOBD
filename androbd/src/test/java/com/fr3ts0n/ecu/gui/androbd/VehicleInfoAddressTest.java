/*
 * Yaris Monitor - the vehicle info answer goes under the computer the filter lets through
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.pvs.PvList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * His review of 1383992a, point 10: the check of c4d1ab37 belongs on the real path - a
 * filter is on, a vehicle info answer arrives, and it is stored under the computer the
 * filter lets through. Nothing in the test sets the answer's address itself: the app
 * does that from the filter.
 */
public class VehicleInfoAddressTest
{
	private static final long START = 1_700_000_000_000L;
	private static final String VIN = "JTDBR32E720123456";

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
			text.append(((EcuDataPv) one).get(EcuDataPv.FID_DESCRIPT)).append('=')
				.append(((EcuDataPv) one).get(EcuDataPv.FID_VALUE)).append('\n');
		}
		return text.toString();
	}

	@Test
	public void theAnswerIsStoredUnderTheComputerTheFilterLetsThrough()
	{
		link.answerDetectionFromTwoComputers();
		link.answerFor("0900", "490050000000");
		// only the computer the filter lets through answers the VIN
		link.answerForComputer(0x7E8, "0902", "490201" + hex(VIN));
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(30000L);

		/* his point 3 after b14: the payload keeps the item count, as the tables in
		   pids.csv expect, and the page drops it for the text it shows; so the page is
		   asked, not the raw payload */
		assertEquals("the filter lets the engine through, so the answer is its own",
			VIN, ComputerRows.rows().get(0).vin);
		assertNull("and it is not filed under the other computer",
			ObdProt.getVehicleInfo("7E9", ComputerRows.PID_VIN));
		String page = pageText();
		org.junit.Assert.assertTrue("the VIN is on the page under the engine: " + page,
			page.contains("Engine (7E8)="));
		org.junit.Assert.assertTrue("with the VIN: " + page, page.contains(VIN));
	}
}
