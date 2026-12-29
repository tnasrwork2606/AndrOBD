/*
 * Yaris Monitor - what the Freeze Frames page says, and when it lets go (point 7)
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * His review of 1383992a, point 7: the Freeze Frames page must say "No freeze frame
 * stored" or "No answer" instead of saying nothing, 020000 must stop repeating, and the
 * live data must be back by the ten second rule.
 */
public class FreezeFramePageTextTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;
	private ServiceSupervisor supervisor;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		// the supervisor decides when the live data comes back, as the trip service does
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

	/** the page's own line, as the app builds it */
	private String pageLine(long askedAtMs)
	{
		return FreezeFramePage.line(!ObdProt.PidPvs.isEmpty(),
			ObdProt.isFreezeFrameAnswered(), askedAtMs, clock.now());
	}

	/** the page says "No freeze frame stored" when the car answered and has none */
	@Test
	public void aCarWithoutAFrameSaysSo()
	{
		connect();
		link.noDataFor("020000", "020200", "020C00");
		ObdProt.PidPvs.clear();
		long asked = clock.now();
		prot.setFreezeFrame_Id(0);
		link.advance(30000L);

		assertEquals("the page says the frame is not stored", FreezeFramePage.NO_FRAME,
			pageLine(asked));
	}

	/** a car which says nothing at all is a different line, after the ten seconds */
	@Test
	public void aCarWhichSaysNothingSaysThatInstead()
	{
		connect();
		// the adapter says nothing at all from now on: no answer, no prompt
		ObdProt.PidPvs.clear();
		long asked = clock.now();
		link.silent(true);
		prot.setFreezeFrame_Id(0);
		link.advance(30000L);

		assertFalse("the car never answered", ObdProt.isFreezeFrameAnswered());
		assertEquals("the page says that the car did not answer", FreezeFramePage.NO_ANSWER,
			pageLine(asked));
	}

	/**
	 * 020000 stops repeating, and the live data comes back by the ten second rule. The
	 * test also prints how often it was asked, which is the answer to his question.
	 */
	@Test
	public void theFrameRequestsStopAndTheLiveDataComesBack()
	{
		connect();
		link.noDataFor("020000", "020200", "020C00");
		ObdProt.PidPvs.clear();
		long asked = clock.now();
		prot.setFreezeFrame_Id(0);
		link.advance(40000L);

		List<Long> frameAsks = link.timesOf("0200");
		StringBuilder times = new StringBuilder("020000 asked at:");
		for (Long one : frameAsks)
		{
			times.append(' ').append(one.longValue() - asked).append(" ms,");
		}
		System.out.println(times.toString());

		assertTrue("the frame was asked at least once: " + times, frameAsks.size() >= 1);
		long last = frameAsks.get(frameAsks.size() - 1).longValue();
		System.out.println("020000 asked " + frameAsks.size() + " times in the ten seconds");
		assertTrue("020000 stops inside the ten second rule, last at "
			+ (last - asked) + " ms: " + times, last - asked <= FreezeFramePage.ANSWER_WAIT_MS);
		assertEquals("and the live data is back", ObdProt.OBD_SVC_DATA, prot.getService());
	}
}
