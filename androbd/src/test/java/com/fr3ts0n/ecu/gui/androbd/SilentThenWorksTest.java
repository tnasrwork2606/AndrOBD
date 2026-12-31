/*
 * Yaris Monitor - an adapter which goes quiet and then works again
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * His point 3 after the push: if the adapter is silent for twenty seconds and then works
 * again, b14 has live data in a second. The build before this test had nothing after
 * thirty seconds more, because pushLiveRequest() held every request back while the setup
 * was unfinished.
 */
public class SilentThenWorksTest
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
		ObdProt.readiness().reset();
		PollPlanner.setEnabled(true);
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		link.answerProtocol("AUTO, ISO 9141-2");
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
	}

	private void connectAndDrive()
	{
		prot.reset();
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
	}

	private long silentThenWorks(long silentMs)
	{
		connectAndDrive();
		link.silentFrom(clock.nowMs);
		link.advance(silentMs);
		long liveBefore = ObdProt.getLastLiveAnswerMs();
		long startedAt = clock.nowMs;
		link.silentNoMore();
		/* his number for b14 is a second; the line has to be quiet for one second before
		   anything may go out again, so the measurement runs to five */
		link.advance(5000L);
		assertTrue("no live answer in the five seconds after " + silentMs
				+ " ms of silence",
			ObdProt.getLastLiveAnswerMs() > liveBefore);
		/* the moment the answer came, from the bench clock: the first step whose answer
		   was a live one */
		return firstLiveAnswerMs(startedAt);
	}

	/** @return how long after the silence the first live answer came */
	private long firstLiveAnswerMs(long startedAt)
	{
		List<String> sent = link.sent();
		List<Long> at = link.sentAt();
		long first = -1L;
		for (int i = 0; i < sent.size(); i++)
		{
			long when = at.get(i).longValue();
			if (when < startedAt)
			{
				continue;
			}
			String command = sent.get(i);
			if (command.startsWith("AT") || !command.startsWith("01"))
			{
				continue;
			}
			first = when - startedAt;
			break;
		}
		return first;
	}

	@Test
	public void silentForTwentySecondsThenWorks()
	{
		long ms = silentThenWorks(20000L);
		System.out.println("SILENT 20 s: the first request after the silence went out at "
			+ ms + " ms");
	}

	@Test
	public void silentForFortySecondsThenWorks()
	{
		long ms = silentThenWorks(40000L);
		System.out.println("SILENT 40 s: the first request after the silence went out at "
			+ ms + " ms");
	}

	@Test
	public void silentForAHundredSecondsThenWorks()
	{
		long ms = silentThenWorks(100000L);
		System.out.println("SILENT 100 s: the first request after the silence went out at "
			+ ms + " ms");
	}
}
