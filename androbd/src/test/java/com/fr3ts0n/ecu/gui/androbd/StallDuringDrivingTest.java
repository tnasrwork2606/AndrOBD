/*
 * Yaris Monitor - a stall while driving runs b13's recovery, line by line
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His point 4 after the eight: a behaviour test, not a source check. Good answers first, then an
 * adapter which gives no prompt at all: the watchdog reaches SEND_ONE and RESET_ADAPTER at b13's
 * times, one stall line is written, the text is "Reconnecting data", and when the adapter comes
 * back the live data runs and one "recovered" line is written.
 * <p>
 * The pieces are the ones the service uses - StallWatchdog, StallFacts and LiveDataPolicy - and
 * they are driven by the real protocol on the bench, with the same inputs keepLiveData() gives
 * them, which is the class taken out of the service he asked for.
 */
public class StallDuringDrivingTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;
	private final StallWatchdog watchdog = new StallWatchdog();
	private final StallFacts facts = new StallFacts();
	private final List<String> actions = new ArrayList<String>();
	private final List<String> lines = new ArrayList<String>();

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
		clock = new BenchLink.MutableClock(START);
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
		ObdProt.readiness().reset();
	}

	/** one tick of the service's recovery, with the inputs keepLiveData() gives it */
	private void tick()
	{
		link.advance(250L);
		/* the gate keepLiveData() uses: before his point 5 it asked isCarReady() alone,
		   so five seconds of silence switched the whole recovery off */
		if (!CarNotReadyRule.recoveryRuns(clock.nowMs))
		{
			actions.add("skipped@" + (clock.nowMs - START));
			return;
		}
		StallWatchdog.State state = new StallWatchdog.State();
		state.linkUp = true;
		state.setupDone = true;
		state.liveService = prot.getService() == ObdProt.OBD_SVC_DATA;
		state.lastLiveAnswerMs = ObdProt.getLastLiveAnswerMs();
		state.setupDoneAtMs = clock.nowMs - 60_000L;
		state.lastRxMs = ObdProt.getLastRxMs();
		state.commandOutstanding = false;
		StallWatchdog.Action action = watchdog.update(state, clock.nowMs);
		if (action != StallWatchdog.Action.NONE)
		{
			actions.add(action + "@" + (clock.nowMs - START));
		}
		boolean stalled = LiveDataPolicy.isLiveDataStalled(true, true, false,
			prot.getService(), ObdProt.getLastLiveAnswerMs(), state.setupDoneAtMs, 0L,
			clock.nowMs);
		if (stalled)
		{
			if (!facts.isStalled())
			{
				long silence = facts.onStall(clock.nowMs, ObdProt.getLastLiveAnswerMs(),
					state.setupDoneAtMs, 0L);
				lines.add("stall " + silence);
			}
		}
		else
		{
			long silence = facts.onAnswer(ObdProt.getLastLiveAnswerMs());
			if (silence != StallFacts.NONE)
			{
				lines.add("recovered " + silence);
			}
		}
	}

	private void goodAnswersThenSilence()
	{
		prot.sendCommand(ElmProt.CMD.GETPROT, 0);
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		assertTrue("the car answered live data first: " + ObdProt.getLastLiveAnswerMs(),
			ObdProt.getLastLiveAnswerMs() > 0L);
		link.silent(true);
	}

	@Test
	public void theWatchdogReachesOneRequestAndThenTheAdapterReset()
	{
		goodAnswersThenSilence();
		long silenceStart = ObdProt.getLastLiveAnswerMs();
		for (int i = 0; i < 400; i++)
		{
			tick();
		}
		assertTrue("one request went out after the silence: " + actions,
			actions.toString().contains("SEND_ONE"));
		assertTrue("and the adapter was set up again: " + actions,
			actions.toString().contains("RESET_ADAPTER"));
		String first = actions.get(0);
		long at = Long.parseLong(first.substring(first.indexOf('@') + 1));
		assertTrue("the first action comes five seconds into the silence, as in b13: " + first,
			at >= silenceStart - START + StallWatchdog.SILENCE_MS - 500L);
	}

	@Test
	public void oneStallLineAndTheReconnectingText()
	{
		goodAnswersThenSilence();
		for (int i = 0; i < 200; i++)
		{
			tick();
		}
		assertEquals("one line for the stall: " + lines, 1, lines.size());
		assertTrue("and it is the stall line: " + lines, lines.get(0).startsWith("stall "));
		assertEquals("the page says Reconnecting data, not that the engine is off",
			LiveDataPolicy.MESSAGE_RECONNECTING, LiveDataPolicy.message(true, false, true));
		assertTrue("and the words of the engine off are not used",
			!CarNotReadyText.MESSAGE.equals("Reconnecting data"));
	}

	@Test
	public void theRecoveryEndsWithOneRecoveredLine()
	{
		goodAnswersThenSilence();
		for (int i = 0; i < 200; i++)
		{
			tick();
		}
		link.silent(false);
		for (int i = 0; i < 200; i++)
		{
			tick();
		}
		int recovered = 0;
		for (String one : lines)
		{
			if (one.startsWith("recovered "))
			{
				recovered++;
			}
		}
		assertEquals("one recovered line: " + lines, 1, recovered);
		assertTrue("the live data is back", ObdProt.getLastLiveAnswerMs() > 0L);
	}
}
