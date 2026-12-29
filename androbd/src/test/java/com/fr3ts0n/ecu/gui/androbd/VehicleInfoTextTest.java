/*
 * Yaris Monitor - what the Vehicle Info page shows, his review point 1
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
 * His review of 1383992a, point 1: the Vehicle Info page sent only 0900 and stopped,
 * because the codes block had been put between the vehicle info and the live data
 * cases and the vehicle info fell into it. This test does not look at the command
 * list: it looks at what the page shows, which is what he sees.
 */
public class VehicleInfoTextTest
{
	private static final long START = 1_700_000_000_000L;
	/** the VIN the simulated car reports */
	private static final String VIN = "JTDBR32E720123456";
	/** the calibration ID the simulated car reports */
	private static final String CALIBRATION = "LGCHK21";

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

	/** @return the text the page shows, one entry per row */
	private String pageText()
	{
		PvList list = VidComputers.build(ComputerRows.rows(prot.getEcuAddresses()), true);
		StringBuilder text = new StringBuilder();
		for (Object one : list.values())
		{
			Object label = ((EcuDataPv) one).get(EcuDataPv.FID_DESCRIPT);
			Object value = ((EcuDataPv) one).get(EcuDataPv.FID_VALUE);
			Object units = ((EcuDataPv) one).get(EcuDataPv.FID_UNITS);
			text.append(label).append('=').append(value).append(units).append('\n');
		}
		return text.toString();
	}

	private void answerVehicleInfo()
	{
		// the car announces the VIN and the calibration ID
		link.answerFor("0900", "490050000000");
		link.answerFor("0902", "490201" + hex(VIN));
		link.answerFor("0904", "490401" + hex(CALIBRATION));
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

	@Test
	public void thePageShowsTheVinAndTheCalibrationOfOneComputer()
	{
		answerVehicleInfo();
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(30000L);

		String page = pageText();
		assertTrue("the VIN is on the page: " + page, page.contains(VIN));
		assertTrue("the calibration ID is on the page: " + page, page.contains(CALIBRATION));
	}

	/**
	 * The page still shows the VIN and the calibration when the fault codes page was
	 * visited first, which is the sequence his review of 1383992a found broken: the
	 * codes block sat in the middle of the service cases.
	 */
	@Test
	public void thePageShowsTheVinAfterTheFaultCodesPageWasVisited()
	{
		answerVehicleInfo();
		link.answerFor("03", "4300");
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		link.advance(10000L);
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(30000L);

		String page = pageText();
		assertTrue("the VIN is on the page: " + page, page.contains(VIN));
		assertTrue("the calibration ID is on the page: " + page, page.contains(CALIBRATION));
	}
}
