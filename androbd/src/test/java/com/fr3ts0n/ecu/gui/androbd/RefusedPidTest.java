/*
 * Yaris Monitor - a refused live PID only skips that PID
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.ecu.prot.obd.RefusedPids;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His point 1 after b14: a negative answer to a live request for one PID only skips
 * that PID. It never changes the service, never clears a list and never touches a page
 * which is reading; the PID is asked again after thirty seconds, and after three
 * refusals only every five minutes; a new connection forgets every refusal.
 */
public class RefusedPidTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.refusedPids().clear();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		PollPlanner.setEnabled(true);
		prot.reset();
		link.answerWithHeaders(true);
		link.advance(20000L);
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.refusedPids().clear();
	}

	/** the car refuses that PID for the moment, the way the BMW refused one */
	private void refuse(String command)
	{
		link.answerFor(command, "7F0122");
	}

	/** @return the live requests which went out since the mark */
	private List<String> liveRequestsSince(int mark)
	{
		List<String> out = new ArrayList<String>();
		for (String one : link.sent().subList(mark, link.sent().size()))
		{
			if (one.startsWith("01") && one.length() >= 4)
			{
				out.add(one.substring(0, 4));
			}
		}
		return out;
	}

	@Test
	public void aRefusedFastPidDoesNotStopTheLiveData()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		refuse("010C1");
		int mark = link.sent().size();
		link.advance(10000L);

		assertEquals("live data is still the service", ObdProt.OBD_SVC_DATA, prot.getService());
		assertFalse("the list is not cleared: " + ObdProt.PidPvs.size(),
			ObdProt.PidPvs.isEmpty());
		List<String> asked = liveRequestsSince(mark);
		assertFalse("the plan goes on: " + asked, asked.isEmpty());
		/* the request which was on the line when the refusal came is not counted; the
		   PID must not come back inside the thirty seconds */
		int askedAgain = 0;
		for (String one : asked)
		{
			if ("010C".equals(one))
			{
				askedAgain++;
			}
		}
		assertTrue("and the refused PID is not asked again at once: " + asked,
			askedAgain <= 1);
	}

	@Test
	public void aRefusedPidIsAskedAgainAfterThirtySeconds()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		refuse("010C1");
		link.advance(10000L);
		assertEquals("one refusal is remembered", 1, ObdProt.refusedPids().refusals(0x0C));

		int mark = link.sent().size();
		link.advance(25000L);
		assertFalse("not before the thirty seconds are over: " + liveRequestsSince(mark),
			liveRequestsSince(mark).contains("010C"));

		mark = link.sent().size();
		link.advance(10000L);
		assertTrue("and then it is asked again: " + liveRequestsSince(mark),
			liveRequestsSince(mark).contains("010C"));
	}

	@Test
	public void threeRefusalsMakeItWaitFiveMinutes()
	{
		long now = clock.now();
		RefusedPids refused = ObdProt.refusedPids();
		refused.note(0x0D, now);
		refused.note(0x0D, now);
		assertTrue("after two refusals it comes back after thirty seconds",
			refused.mayAsk(0x0D, now + 30000L));
		refused.note(0x0D, now);
		assertEquals("three refusals are counted", 3, refused.refusals(0x0D));
		assertFalse("and then it waits five minutes",
			refused.mayAsk(0x0D, now + 30000L));
		assertTrue("until they are over", refused.mayAsk(0x0D, now + 300000L));
	}

	@Test
	public void aRefusedCodeRequestEndsOnlyThatRequest()
	{
		// the car refuses the stored codes request (its own service, 0x03), and
		// answers the other two
		link.answerFor("03", "7F0322");
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		link.advance(15000L);

		assertEquals("the codes page is still the service", ObdProt.OBD_SVC_READ_CODES,
			prot.getService());
		List<String> asked = new ArrayList<String>();
		for (String one : link.sent())
		{
			if (one.startsWith("0"))
			{
				asked.add(one);
			}
		}
		assertTrue("its other questions went on: " + asked, asked.contains("07"));
		assertTrue("both of them: " + asked, asked.contains("0A"));
	}

	@Test
	public void refusalsForAMinuteDoNotStopTheLiveData()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		refuse("010C1");
		refuse("010D1");
		refuse("01051");
		for (int i = 0; i < 12; i++)
		{
			link.advance(5000L);
			assertEquals("the live data is still the service after " + (i + 1) * 5 + " s",
				ObdProt.OBD_SVC_DATA, prot.getService());
		}
		assertFalse("and the list is still there", ObdProt.PidPvs.isEmpty());
	}

	@Test
	public void aBusyRepeatDoesNotLoopForEver()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		link.answerFor("010C1", "7F0121");
		int mark = link.sent().size();
		link.advance(30000L);

		int repeats = 0;
		for (String one : link.sent().subList(mark, link.sent().size()))
		{
			if ("010C1".equals(one))
			{
				repeats++;
			}
		}
		assertTrue("the busy request is not repeated for ever: " + repeats, repeats <= 4);
		assertEquals("and the service did not change", ObdProt.OBD_SVC_DATA, prot.getService());
	}
}
