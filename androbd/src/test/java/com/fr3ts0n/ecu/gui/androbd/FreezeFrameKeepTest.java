/*
 * Yaris Monitor - the Freeze Frames page keeps its own values (his first fix)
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
 * His first fix after cee5254b: the Freeze Frames page and the live data share one list,
 * so once the supervisor brought the live data back, live answers appeared on the page
 * and "No freeze frame stored" disappeared. The page now keeps its own copy from the
 * moment it is done, and shows only that copy until he leaves the page or opens it
 * again, while the live data and the trip go on in the background.
 */
public class FreezeFrameKeepTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;
	private ServiceSupervisor supervisor;
	private FreezeFramePage.Keeper keeper;
	private long asked;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		supervisor = new ServiceSupervisor();
		link.driveWith(supervisor);
		prot.reset();
		PollPlanner.setEnabled(true);
		keeper = new FreezeFramePage.Keeper();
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

	/** the page's text: its line, then the values it shows */
	private String pageText()
	{
		PvList shown = keeper.values(ObdProt.PidPvs);
		StringBuilder text = new StringBuilder();
		text.append(FreezeFramePage.line(!shown.isEmpty(),
			ObdProt.isFreezeFrameAnswered(), asked, clock.now())).append('\n');
		for (Object one : shown.values())
		{
			EcuDataPv pv = (EcuDataPv) one;
			text.append(pv.get(EcuDataPv.FID_DESCRIPT)).append('=')
				.append(pv.get(EcuDataPv.FID_VALUE)).append('\n');
		}
		return text.toString();
	}

	/** the page is opened and runs for twelve seconds, as the app drives it */
	private void openThePageAndWait()
	{
		ObdProt.PidPvs.clear();
		asked = clock.now();
		prot.setFreezeFrame_Id(0);
		for (int i = 0; i < 12; i++)
		{
			link.advance(1000L);
			boolean done = prot.hasPageValuesRead()
				|| (asked > 0L && clock.now() - asked >= FreezeFramePage.ANSWER_WAIT_MS);
			keeper.freezeIfDone(done, ObdProt.PidPvs);
		}
	}

	/** @return true when the live list has values again */
	private boolean liveDataIsBack()
	{
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(30000L);
		return !ObdProt.PidPvs.isEmpty();
	}

	/** A car with a frame: the page keeps the frame while the live data runs. */
	@Test
	public void theFrameStaysOnThePageWhileLiveDataRuns()
	{
		connect();
		link.answerFor("020000", "4200C0000000");
		link.answerFor("020C00", "420C1AF8");
		openThePageAndWait();

		String page = pageText();
		assertFalse("the frame's value is on the page: " + page, page.isEmpty());
		assertTrue("and it is a value of the frame: " + page, page.contains("="));
		assertFalse("no line about a missing frame: " + page,
			page.contains(FreezeFramePage.NO_FRAME));

		String before = pageText();
		assertTrue("the live data is back in the background", liveDataIsBack());
		assertEquals("and the page has not changed", before, pageText());
	}

	/** A car with no frame: the page keeps saying so while the live data runs. */
	@Test
	public void theLineOfACarWithoutAFrameStays()
	{
		connect();
		link.noDataFor("020000", "020C00");
		openThePageAndWait();

		assertTrue("the page says the frame is not stored: " + pageText(),
			pageText().contains(FreezeFramePage.NO_FRAME));
		String before = pageText();
		/* the live data runs on for half a minute: the page keeps its line, and no live
		   value appears on it (the page of a car with a frame covers the live list too) */
		link.advance(30000L);
		assertEquals("and the page has not changed", before, pageText());
		assertTrue("it still says the frame is not stored: " + pageText(),
			pageText().contains(FreezeFramePage.NO_FRAME));
	}

	/** A car which says nothing at all: the page says that, and keeps saying it. */
	@Test
	public void theLineOfACarWhichSaysNothingStays()
	{
		connect();
		link.silent(true);
		openThePageAndWait();

		assertTrue("the page says there is no answer: " + pageText(),
			pageText().contains(FreezeFramePage.NO_ANSWER));
		String before = pageText();
		link.advance(30000L);
		assertEquals("and it has not changed", before, pageText());
	}
}
