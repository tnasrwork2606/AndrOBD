/*
 * Yaris Monitor - the Vehicle Info page on a car whose adapter refuses the filter
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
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
 * His review of 1383992a, point 2: on his Honda the adapter answers "?" to the
 * filter, and the app asked ATCRA18DAF110, ATCRA, ATCRA18DAF110, ATCRA ... for ever
 * and never asked the car anything. After the first refusal the filter is not tried
 * again on that connection, each page's questions go out one time without it, and a
 * value which cannot be given to one computer is shown without a computer name.
 * <p>
 * The test reads the page, not the commands: what he sees is the page.
 */
public class RefusedFilterPageTest
{
	private static final long START = 1_700_000_000_000L;
	/** the engine of his Honda, 29 bit */
	private static final String ENGINE = "18DAF110";
	/** the second computer of his Honda */
	private static final String OTHER = "18DAF11D";
	/** the VIN the car gives to the first ask */
	private static final String VIN = "JHMFA16586S123456";
	/** the VIN a second pass over the computers would report */
	private static final String VIN_OTHER_PASS = "JHMFA16586S999999";
	/** the calibration ID */
	private static final String CALIBRATION = "HONDA21";
	/** the heading the page must use for a value which belongs to no named computer */
	private static final String NOT_NAMED = "Computer not named";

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

	/**
	 * @param page the page's text
	 * @param line the line of the value
	 * @return the heading the value is filed under
	 */
	private static String headingOf(String page, String line)
	{
		String[] lines = page.split("\n");
		for (int i = 1; i < lines.length; i++)
		{
			if (lines[i].startsWith(line))
			{
				return lines[i - 1];
			}
		}
		return "the value is not on the page";
	}

	/** the two computers are found, and the adapter answers "?" to every filter */
	private void connectWithARefusingAdapter()
	{
		link.answerDetectionFromTwoComputers(ENGINE, OTHER);
		link.refuseTheFilter(true);
		link.answerFor("0900", "490050000000");
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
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

	/**
	 * The page shows the car's values once, under a heading which names no computer:
	 * nothing on the line says which computer answered, so the value must not be
	 * filed under the engine or under the other computer.
	 */
	@Test
	public void thePageShowsTheValuesOnceWithoutAComputerName()
	{
		connectWithARefusingAdapter();
		/* The car gives the same VIN to every ask, but a second pass over the two
		   computers would end with this other one, so the page would show it. The
		   page asks the vehicle info once and its last PID one more time before it
		   knows that it has wrapped, as it did in b13, so the first two answers are
		   the car's own. */
		String vin = "490201" + hex(VIN);
		String otherPass = "490201" + hex(VIN_OTHER_PASS);
		link.answerInOrder("0902", vin, vin, otherPass, otherPass);
		link.answerFor("0904", "490401" + hex(CALIBRATION));
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(30000L);

		String page = pageText();
		assertTrue("the VIN is on the page: " + page, page.contains(VIN));
		assertTrue("the calibration ID is on the page: " + page, page.contains(CALIBRATION));
		assertFalse("the questions were asked once, not once per computer: " + page,
			page.contains(VIN_OTHER_PASS));
		// the heading the VIN is filed under is the one which names no computer: not
		// the engine and not the other computer
		String heading = headingOf(page, "VIN=" + VIN);
		assertTrue("the VIN is filed under a heading without a computer name: " + page,
			heading.startsWith(NOT_NAMED + "="));
		assertFalse("not under the engine: " + page, heading.startsWith("Engine"));
		assertFalse("not under the other computer: " + page,
			heading.startsWith("Computer " + OTHER));
	}

	/**
	 * His rule for the refused filter: only one block, the one which names no computer,
	 * with the values which arrived. No block for a computer the app could not ask
	 * alone, and no "No answer" for a question never asked.
	 */
	@Test
	public void onlyTheUnnamedBlockIsShownWhenTheFilterIsRefused()
	{
		connectWithARefusingAdapter();
		link.answerFor("0902", "490201" + hex(VIN));
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(30000L);

		String page = pageText();
		assertTrue("the value which arrived is on the page: " + page, page.contains(VIN));
		assertTrue("under the block which names no computer: " + page,
			page.contains(NOT_NAMED + "="));
		assertFalse("and there is no block for the engine: " + page,
			page.contains("Engine ("));
		assertFalse("nor for the other computer: " + page,
			page.contains("Computer " + OTHER + "="));
	}

	/**
	 * And when nothing arrived at all, the page says "No answer" one time.
	 */
	@Test
	public void aCarWhichSaysNothingSaysNoAnswerOnce()
	{
		connectWithARefusingAdapter();
		// the adapter says nothing from now on: no answer, no prompt
		link.silent(true);
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(30000L);

		String page = pageText();
		int at = page.indexOf(VidComputers.NO_ANSWER);
		assertTrue("the page says that there is no answer: " + page, at >= 0);
		assertEquals("and it says it one time: " + page, at,
			page.lastIndexOf(VidComputers.NO_ANSWER));
	}

	/**
	 * The page finishes its one pass: a value the car did not answer says so, instead
	 * of saying that it is still reading. Before the refusal was taken as final the
	 * page never got that far.
	 */
	@Test
	public void thePageFinishesAndSaysNoAnswer()
	{
		connectWithARefusingAdapter();
		link.answerFor("0902", "490201" + hex(VIN));
		link.noDataFor("0904");
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		link.advance(30000L);

		String page = pageText();
		assertTrue("the VIN is on the page: " + page, page.contains(VIN));
		assertTrue("the calibration ID which was not answered says so: " + page,
			page.contains("Calibration ID=" + VidComputers.NO_ANSWER));
	}
}
