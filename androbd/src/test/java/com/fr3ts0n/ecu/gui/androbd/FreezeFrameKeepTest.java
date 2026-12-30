/*
 * Yaris Monitor - the Freeze Frames page keeps the frame the protocol took
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His review of 0d802bba, point 1: the copy of the frame is taken in the protocol, in
 * setService(), at the moment the service leaves the freeze frames. His car shows why
 * the copy cannot be taken in the page: the trip service's timer (one second) brings
 * the live data back on its own, and the page's timer (a quarter second) can fall after
 * it, so a copy taken from the page holds live answers. Here the two timers run at the
 * offsets he named, the car gives live values which are not the frame's, and every case
 * checks that the live values really had arrived in the list and that none of them is on
 * the page.
 * <p>
 * His fix after 0d802bba: the frame number now has its own byte, so a chosen frame is
 * really asked, and a new choice starts the page again.
 */
public class FreezeFrameKeepTest
{
	private static final long START = 1_700_000_000_000L;

	/** the trip service's own timer */
	private static final long SERVICE_MS = 1000L;

	/** the page's own timer */
	private static final long PAGE_MS = 250L;

	/** the distances he named between the two timers */
	private static final long[] OFFSETS = {0L, 50L, 100L, 200L, 249L};

	/** how long the live data runs after the page is over */
	private static final long LIVE_RUN_MS = 30000L;

	/** the PID the car answers differently in the frame and in the live data */
	private static final int LIVE_PID = 0x0C;

	/** the frame the car has, and the one he chooses second */
	private static final int FRAME = 0;
	private static final int OTHER_FRAME = 1;
	/** a frame the car does not have */
	private static final int MISSING_FRAME = 2;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;
	private ServiceSupervisor supervisor;
	private long asked;
	private FreezeFramePage.Shown page;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		/* the bench moves a millisecond at a time, so the two timers can sit at their
		   own offsets; the supervisor's tick is the test's, not the bench's */
		link.setStepMs(1L);
		link.stopAutoDrive();
		supervisor = new ServiceSupervisor();
		link.driveWith(supervisor);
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

	/** the car of the bench: PID 02, 0C and 0D are supported in a frame, and it has two */
	private void theCarHasTwoFrames()
	{
		link.answerFor("020000", "42000000180000");
		link.answerFor("020C00", "420C001AF8");
		link.answerFor("020D00", "420D000FA0");
		link.answerFor("020001", "42000100180000");
		link.answerFor("020C01", "420C012EE0");
		link.answerFor("020D01", "420D011F40");
	}

	/**
	 * Runs the bench for a stretch with the trip service's timer and the page's timer
	 * at their own offsets: the page is what it shows at the end of the stretch.
	 *
	 * @param ms how much time passes
	 * @param offset how far the page's timer sits behind the service's timer
	 */
	private void run(long ms, long offset)
	{
		long end = clock.now() + ms;
		long nextService = clock.now();
		long nextPage = clock.now() + offset;
		while (clock.now() < end)
		{
			link.advance(1L);
			long now = clock.now();
			if (now >= nextService)
			{
				// the trip service's tick, exactly as it drives the supervisor
				link.tickSupervisor();
				nextService += SERVICE_MS;
			}
			if (now >= nextPage)
			{
				page = FreezeFramePage.shown(prot.getFreezeFrameCopy(), ObdProt.PidPvs,
					ObdProt.isFreezeFrameAnswered(), asked, now);
				nextPage += PAGE_MS;
			}
		}
	}

	/** the page's text: its line, then the values it shows */
	private String pageText()
	{
		StringBuilder text = new StringBuilder(page.line).append('\n');
		for (Object one : page.values.values())
		{
			EcuDataPv pv = (EcuDataPv) one;
			text.append(pv.get(EcuDataPv.FID_DESCRIPT)).append('=')
				.append(pv.get(EcuDataPv.FID_VALUE)).append('\n');
		}
		return text.toString();
	}

	/** the values the live data holds now, as the page would print them */
	private List<String> liveValues()
	{
		List<String> out = new ArrayList<String>();
		for (Object one : ObdProt.PidPvs.values())
		{
			out.add(String.valueOf(((EcuDataPv) one).get(EcuDataPv.FID_VALUE)));
		}
		return out;
	}

	/** @return the value the list holds for a PID, or null when it has no row for it */
	private String valueOf(com.fr3ts0n.pvs.PvList list, int pid)
	{
		for (Object one : list.values())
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

	/** the page is opened the way the app opens it, on the frame the car has */
	private void openThePage()
	{
		prot.clearFreezeFrameCopy();
		ObdProt.PidPvs.clear();
		asked = clock.now();
		prot.setFreezeFrame_Id(FRAME);
	}

	/**
	 * The live data really is running - its values are in the list - and the page shows
	 * its own value for the PID the car answers differently, not the live one.
	 *
	 * @param where the case which is running, for the message
	 */
	private void assertNoLiveValueOnThePage(String where)
	{
		assertFalse(where + ": the live data is running, its values are in the list",
			liveValues().isEmpty());
		String live = valueOf(ObdProt.PidPvs, LIVE_PID);
		assertNotNull(where + ": the live data has a value for PID " + LIVE_PID, live);
		if (page.values.isEmpty())
		{
			// a car which gave no frame: the page holds no values, only its own line
			assertTrue(where + ": the page says what it found: " + pageText(),
				pageText().contains(FreezeFramePage.NO_FRAME)
					|| pageText().contains(FreezeFramePage.NO_ANSWER));
			return;
		}
		String onThePage = valueOf(page.values, LIVE_PID);
		assertNotNull(where + ": the page has a row for PID " + LIVE_PID, onThePage);
		assertFalse(where + ": the page shows the live value of PID " + LIVE_PID
			+ " (" + live + "): " + pageText(), live.equals(onThePage));
	}

	/** @return the frame requests which went out, oldest first */
	private List<String> frameRequests()
	{
		List<String> out = new ArrayList<String>();
		for (String one : link.sent())
		{
			if (one.startsWith("02"))
			{
				out.add(one);
			}
		}
		return out;
	}

	/** A car with a frame: the page keeps the frame, at every offset of the two timers. */
	@Test
	public void theFrameStaysOnThePageWhateverTheTwoTimersDo()
	{
		for (long offset : OFFSETS)
		{
			setUp();
			String where = "offset " + offset;
			connect();
			theCarHasTwoFrames();
			openThePage();
			run(12000L, offset);

			assertNotNull(where + ": the protocol took the page's copy", prot.getFreezeFrameCopy());
			String frame = pageText();
			assertTrue(where + ": the frame's own rpm is on the page: " + frame,
				frame.contains("Engine RPM=1726.0"));
			assertTrue(where + ": and the frame's own speed: " + frame,
				frame.contains("Vehicle Speed=15.0"));
			assertFalse(where + ": no line about a missing frame: " + frame,
				frame.contains(FreezeFramePage.NO_FRAME));

			run(LIVE_RUN_MS, offset);
			assertEquals(where + ": and the page has not changed", frame, pageText());
			assertNoLiveValueOnThePage(where);
			tearDown();
		}
	}

	/** A car with no frame: the page keeps its line, at every offset of the two timers. */
	@Test
	public void theLineOfACarWithoutAFrameStaysWhateverTheTwoTimersDo()
	{
		for (long offset : OFFSETS)
		{
			setUp();
			String where = "offset " + offset;
			connect();
			link.noDataFor("020000", "020C00", "020D00");
			openThePage();
			run(12000L, offset);

			assertNotNull(where + ": the protocol took the page's copy", prot.getFreezeFrameCopy());
			String line = pageText();
			assertTrue(where + ": the page says the frame is not stored: " + line,
				line.contains(FreezeFramePage.NO_FRAME));

			run(LIVE_RUN_MS, offset);
			assertEquals(where + ": and the page has not changed", line, pageText());
			assertNoLiveValueOnThePage(where);
			tearDown();
		}
	}

	/** A car which says nothing: the page says so, at every offset of the two timers. */
	@Test
	public void theLineOfACarWhichSaysNothingStaysWhateverTheTwoTimersDo()
	{
		for (long offset : OFFSETS)
		{
			setUp();
			String where = "offset " + offset;
			connect();
			// the frame requests are left unanswered; the live data is answered as usual
			link.noReplyFor("020000", "020C00", "020D00");
			openThePage();
			run(12000L, offset);

			assertNotNull(where + ": the protocol took the page's copy", prot.getFreezeFrameCopy());
			String line = pageText();
			assertTrue(where + ": the page says there is no answer: " + line,
				line.contains(FreezeFramePage.NO_ANSWER));

			run(LIVE_RUN_MS, offset);
			assertEquals(where + ": and the page has not changed", line, pageText());
			assertNoLiveValueOnThePage(where);
			tearDown();
		}
	}

	/**
	 * Another frame chosen after the page is over: the frame is really asked, also when
	 * the live data has taken the page already, and the page shows the new frame and
	 * never a live value.
	 */
	@Test
	public void anotherFrameIsReallyAskedWhateverTheTwoTimersDo()
	{
		for (long offset : OFFSETS)
		{
			setUp();
			String where = "offset " + offset;
			connect();
			theCarHasTwoFrames();
			openThePage();
			run(12000L, offset);
			String first = pageText();
			run(LIVE_RUN_MS, offset);
			assertNoLiveValueOnThePage(where + ", before the second frame");

			// he chooses another frame while the live data is running
			asked = clock.now();
			prot.setFreezeFrame_Id(OTHER_FRAME);
			run(12000L, offset);

			assertTrue(where + ": the second frame is really asked: " + frameRequests(),
				frameRequests().contains("020C01"));
			assertTrue(where + ": and its own values are asked: " + frameRequests(),
				frameRequests().contains("020D01"));
			assertNotNull(where + ": the protocol took the copy again", prot.getFreezeFrameCopy());
			String second = pageText();
			assertFalse(where + ": the page has changed with the new frame: " + second,
				first.equals(second));
			assertTrue(where + ": the page shows the new frame's rpm: " + second,
				second.contains("Engine RPM=3000.0"));
			run(LIVE_RUN_MS, offset);
			assertEquals(where + ": and the new frame stays", second, pageText());
			assertNoLiveValueOnThePage(where + ", after the second frame");
			tearDown();
		}
	}

	/**
	 * Another frame chosen while the page is still reading: the page starts again and
	 * holds the values of the frame he chose, never a mix of the two.
	 */
	@Test
	public void anotherFrameIsAskedWhileThePageIsStillReading()
	{
		for (long offset : OFFSETS)
		{
			setUp();
			String where = "offset " + offset;
			connect();
			theCarHasTwoFrames();
			openThePage();
			// the frame's values have arrived, but the page is not over yet
			run(2000L, offset);
			assertTrue(where + ": the first frame is on the page: " + pageText(),
				pageText().contains("Engine RPM=1726.0"));

			asked = clock.now();
			prot.setFreezeFrame_Id(OTHER_FRAME);
			run(12000L, offset);

			assertTrue(where + ": the second frame is asked: " + frameRequests(),
				frameRequests().contains("020C01"));
			String text = pageText();
			assertTrue(where + ": and its value is the page: " + text,
				text.contains("Engine RPM=3000.0"));
			assertFalse(where + ": no value of the frame before it: " + text,
				text.contains("Engine RPM=1726.0"));
			assertNoLiveValueOnThePage(where);
			tearDown();
		}
	}

	/** A frame the car does not have: the page says the frame is not stored. */
	@Test
	public void aFrameTheCarDoesNotHaveSaysSo()
	{
		for (long offset : OFFSETS)
		{
			setUp();
			String where = "offset " + offset;
			connect();
			theCarHasTwoFrames();
			link.noDataFor("020002", "020C02", "020D02");
			openThePage();
			run(2000L, offset);

			asked = clock.now();
			prot.setFreezeFrame_Id(MISSING_FRAME);
			run(12000L, offset);

			assertTrue(where + ": the missing frame is asked: " + frameRequests(),
				frameRequests().contains("020C02"));
			assertTrue(where + ": the page says the frame is not stored: " + pageText(),
				pageText().contains(FreezeFramePage.NO_FRAME));
			tearDown();
		}
	}

	/**
	 * Frame 0 is the frame the car has, and its requests are exactly the ones b13 sends
	 * for the PIDs this car's frame holds: 020000, 020C00 and 020D00, in that order.
	 */
	@Test
	public void theCommandsOfFrameZeroAreTheOnesOfB13()
	{
		connect();
		theCarHasTwoFrames();
		openThePage();
		run(12000L, 0L);

		List<String> firstFour = new ArrayList<String>();
		for (String one : frameRequests())
		{
			if (!firstFour.contains(one))
			{
				firstFour.add(one);
			}
			if (firstFour.size() == 3)
			{
				break;
			}
		}
		assertEquals("the requests of frame 0, as b13 sends them: " + frameRequests(),
			java.util.Arrays.asList("020000", "020C00", "020D00"), firstFour);
	}
}
