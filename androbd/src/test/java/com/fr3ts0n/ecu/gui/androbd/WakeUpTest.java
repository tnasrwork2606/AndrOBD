/*
 * Yaris Monitor - a car which was asleep when the link came up wakes up
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.ecu.prot.obd.SupportedPids;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His review of 7428e4e4, point 1: a car which is asleep when the link comes up has to be
 * found once it answers. 197cba74 found both computers after 180 seconds of silence; that
 * build did not, because the ATH0 which waited behind the search went out before the car
 * had answered, so the answer carried no address.
 * <p>
 * Everything here runs the way the app runs it: the real ServiceSupervisor, a tick every
 * second, the adapter answering after 60 ms or after 250 ms, and the next request straight
 * after the prompt. Nothing is started by hand.
 */
public class WakeUpTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long TICK_MS = 1000L;
	private static final long STEP_MS = 250L;

	private static final long[] ASLEEP_MS = {20000L, 60000L, 180000L, 400000L};
	private static final String[] ANSWERS = {"NO DATA", "UNABLE TO CONNECT", "7F0122"};

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;
	private ServiceSupervisor supervisor;

	@Before
	public void setUp()
	{
		PollPlanner.setEnabled(true);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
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

	/** a fresh link on a fresh bench, driven by the real supervisor */
	private void newBench(String car, long answerMs)
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.resetLinkState();
		ObdProt.resetFixedPid();
		ObdProt.readiness().reset();
		PollPlanner.reset();
		SupportedPids.reset();
		PollPlanner.setEnabled(true);
		sinceTickMs = 0L;
		LiveDataValues.clearAll();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		supervisor = new ServiceSupervisor();
		link.driveWith(supervisor);
		link.stopAutoDrive();
		link.setStepMs(STEP_MS);
		link.answerEvery(answerMs);
		if ("Honda".equals(car))
		{
			ObdProt.setCanProtocol(true);
			link.answerDetectionFromTwoComputers("18DAF111", "18DAF11D");
			link.answerWithHeaders(true);
			link.answerProtocol("AUTO, ISO 15765-4 (CAN 29/500)");
		}
		else if ("BMW".equals(car))
		{
			ObdProt.setCanProtocol(true);
			link.answerDetectionFromTwoComputers("7E8", "7E9");
			link.answerWithHeaders(true);
			link.answerProtocol("AUTO, ISO 15765-4 (CAN 11/500)");
		}
		else
		{
			link.answerProtocol("AUTO, ISO 9141-2");
		}
	}

	/** the clock moves, the protocol is ticked and the supervisor every second */
	/** the milliseconds since the supervisor's last tick, across the calls to run() */
	private long sinceTickMs;

	private void run(long ms)
	{
		long done = 0L;
		while (done < ms)
		{
			link.advance(STEP_MS);
			done += STEP_MS;
			sinceTickMs += STEP_MS;
			if (sinceTickMs >= TICK_MS)
			{
				sinceTickMs -= TICK_MS;
				link.tickSupervisor();
			}
		}
	}

	/** the answer of the car, from now on */
	private void asleep(String answer, long ms)
	{
		if ("NO DATA".equals(answer))
		{
			link.noDataFrom(clock.nowMs);
		}
		else if ("UNABLE TO CONNECT".equals(answer))
		{
			link.carOff("UNABLE TO CONNECT", Long.MAX_VALUE);
		}
		else
		{
			link.refuseFrom(clock.nowMs);
		}
		run(ms);
	}

	/** the car answers again */
	private void wakeUp(String answer)
	{
		if ("NO DATA".equals(answer))
		{
			link.noDataNoMore();
		}
		else if ("UNABLE TO CONNECT".equals(answer))
		{
			link.carOff("UNABLE TO CONNECT", clock.nowMs);
		}
		else
		{
			link.refuseNoMore();
		}
	}

	/** @return how often a command was sent */
	private int sent(String command)
	{
		int count = 0;
		for (String one : link.sent())
		{
			if (command.equals(one))
			{
				count++;
			}
		}
		return count;
	}

	/** @return the computers found, for the message */
	private String found()
	{
		return prot.getEcuAddresses().toString();
	}

	/** the whole wake-up matrix of one car, as the failures it produced */
	private List<String> wakeUps(String car, long answerMs)
	{
		List<String> problems = new ArrayList<String>();
		for (String answer : ANSWERS)
		{
			for (long asleepMs : ASLEEP_MS)
			{
				newBench(car, answerMs);
				prot.reset();
				asleep(answer, asleepMs);
				int liveBefore = link.liveAnswers();
				wakeUp(answer);
				/* his rule: one attempt every ten seconds once the first two minutes are
				   over, so the data has to be back inside about eleven seconds */
				long limit = asleepMs > 120000L ? 11000L : 15000L;
				long waited = 0L;
				while (link.liveAnswers() <= liveBefore && waited < limit)
				{
					run(STEP_MS);
					waited += STEP_MS;
				}
				String where = car + " / " + answer + " / asleep " + (asleepMs / 1000)
					+ " s / answers after " + answerMs + " ms";
				if (link.liveAnswers() <= liveBefore)
				{
					problems.add(where + ": no live data within " + limit + " ms, computers "
						+ found());
					continue;
				}
				/* the live data is back inside his eleven seconds; the detection of the
				   computers follows it in the same request stream, so the run continues a
				   little and the detection is judged after it */
				/* the poll runs through the list of the engine, so the three values
				   need a few seconds of live data before they are all there */
				run(10000L);
				/* his review after b14: the data itself, not the command which asked for
				   it. A car whose list of supported PIDs came from the other computer
				   answers 0105 and 0121 and never asks for rpm, speed or throttle, and
				   every check above still passed. */
				if (!LiveDataValues.complete())
				{
					problems.add(where + ": the live data is not there, " + LiveDataValues.text()
						+ ", status " + prot.getStatus());
				}
				if ("Honda".equals(car))
				{
					if (!prot.getEcuAddresses().contains(Integer.valueOf(0x18DAF111)))
					{
						problems.add(where + ": the engine 18DAF111 was not found, computers "
							+ found());
					}
					if (!prot.getEcuAddresses().contains(Integer.valueOf(0x18DAF11D)))
					{
						problems.add(where + ": the second computer 18DAF11D was not found, "
							+ "computers " + found());
					}
					if (link.filterAddress() != 0x18DAF111)
					{
						problems.add(where + ": the filter is not on the engine, it is 0x"
							+ Integer.toHexString(link.filterAddress()));
					}
					/* his decision: after 7F 01 22 the first detection heard nothing but
					   refusals, so the computers are detected once more - exactly one
					   more ATH1, and only in that case */
					int ath1Wanted = "7F0122".equals(answer) ? 2 : 1;
					if (sent("ATH1") != ath1Wanted)
					{
						problems.add(where + ": " + sent("ATH1") + " times ATH1, "
							+ ath1Wanted + " is what he asked for");
					}
					/* the fingerprint keeps each computer's supported PIDs under its own
					   address, so the engine's answer has to be there under 18DAF111 */
					if (SupportedPids.answer(0, "18DAF111") == null)
					{
						problems.add(where + ": the fingerprint has no answer of 18DAF111, "
							+ "the addresses are " + SupportedPids.addresses());
					}
				}
				else if ("BMW".equals(car))
				{
					if (!prot.getEcuAddresses().contains(Integer.valueOf(0x7E8)))
					{
						problems.add(where + ": the engine 7E8 was not found, computers "
							+ found());
					}
					int ath1Wanted = "7F0122".equals(answer) ? 2 : 1;
					if (sent("ATH1") != ath1Wanted)
					{
						problems.add(where + ": " + sent("ATH1") + " times ATH1, "
							+ ath1Wanted + " is what he asked for");
					}
				}
				else if (sent("ATH1") > ("7F0122".equals(answer) ? 2 : 1))
				{
					problems.add(where + ": " + sent("ATH1")
						+ " times ATH1 on the Yaris, at most one detection"
						+ ("7F0122".equals(answer) ? " and one after a refusal" : ""));
				}
			}
		}
		return problems;
	}

	@Test(timeout = 120000)
	public void theHondaWakesUpAndBothComputersAreFound()
	{
		List<String> problems = wakeUps("Honda", 60L);
		problems.addAll(wakeUps("Honda", 250L));
		assertTrue("the Honda after a wake-up: " + problems, problems.isEmpty());
	}

	@Test(timeout = 120000)
	public void theBmwWakesUpAndTheEngineIsFound()
	{
		List<String> problems = wakeUps("BMW", 60L);
		problems.addAll(wakeUps("BMW", 250L));
		assertTrue("the BMW after a wake-up: " + problems, problems.isEmpty());
	}

	@Test(timeout = 120000)
	public void theYarisWakesUpAndGetsLiveData()
	{
		List<String> problems = wakeUps("Yaris", 60L);
		problems.addAll(wakeUps("Yaris", 250L));
		assertTrue("the Yaris after a wake-up: " + problems, problems.isEmpty());
	}

	/**
	 * His point 3 after the push: the adapter gives no prompt for more than two minutes and
	 * then works again. The table shows nothing sent after the second minute, and 197cba74
	 * keeps asking. Driven through the complete path - the supervisor, the watchdog with the
	 * actions the service takes, and the setup restart - the data has to be back within about
	 * eleven seconds of the adapter working again.
	 */
	@Test(timeout = 120000)
	public void noPromptForMoreThanTwoMinutesThenWorks()
	{
		List<String> problems = new ArrayList<String>();
		for (long silentMs : new long[] {130000L, 180000L, 240000L})
		{
			newBench("Honda", 250L);
			prot.reset();
			run(20000L);
			int liveBefore = link.liveAnswers();
			assertTrue("live data flows before the silence", liveBefore > 0);
			StallWatchdog watchdog = new StallWatchdog();
			long setupDoneAtMs = clock.nowMs;
			long lastRestartMs = 0L;
			link.silentFrom(clock.nowMs);
			long done = 0L;
			while (done < silentMs)
			{
				link.advance(STEP_MS);
				done += STEP_MS;
				if (done % TICK_MS != 0L)
				{
					continue;
				}
				link.tickSupervisor();
				StallWatchdog.State state = new StallWatchdog.State();
				state.linkUp = true;
				state.setupDone = true;
				state.liveService = prot.getService() == ObdProt.OBD_SVC_DATA;
				state.lastLiveAnswerMs = ObdProt.getLastLiveAnswerMs();
				state.setupDoneAtMs = setupDoneAtMs;
				state.lastRxMs = ObdProt.getLastRxMs();
				state.commandOutstanding = prot.isLineBusy();
				StallWatchdog.Action action = watchdog.update(state, clock.nowMs);
				if (action == StallWatchdog.Action.SEND_ONE)
				{
					prot.requestOneNow();
				}
				else if (action == StallWatchdog.Action.RESET_ADAPTER
					&& clock.nowMs - lastRestartMs >= SetupRestart.MIN_GAP_MS)
				{
					lastRestartMs = clock.nowMs;
					prot.reset();
				}
			}
			String where = "no prompt for " + (silentMs / 1000) + " s";
			int liveNow = link.liveAnswers();
			link.silentNoMore();
			long waited = 0L;
			while (link.liveAnswers() <= liveNow && waited < 11000L)
			{
				run(STEP_MS);
				waited += STEP_MS;
			}
			if (link.liveAnswers() <= liveNow)
			{
				problems.add(where + ": no live data within 11000 ms after the adapter "
					+ "worked again, status " + prot.getStatus());
			}
		}
		assertTrue("the adapter gave no prompt: " + problems, problems.isEmpty());
	}

	/** a car which answers, then stalls while driving: nothing is detected again */
	@Test(timeout = 120000)
	public void aStallWhileDrivingDetectsNothing()
	{
		List<String> problems = new ArrayList<String>();
		for (long stallMs : new long[] {30000L, 90000L, 180000L})
		{
			newBench("Honda", 250L);
			prot.reset();
			run(20000L);
			int ath1Before = sent("ATH1");
			int liveBefore = link.liveAnswers();
			assertTrue("live data flows before the stall", liveBefore > 0);
			link.carOff("UNABLE TO CONNECT", clock.nowMs + stallMs);
			run(stallMs);
			long waited = 0L;
			while (link.liveAnswers() <= liveBefore && waited < 20000L)
			{
				run(STEP_MS);
				waited += STEP_MS;
			}
			String where = "stall of " + (stallMs / 1000) + " s while driving";
			if (link.liveAnswers() <= liveBefore)
			{
				problems.add(where + ": no live data came back");
			}
			if (sent("ATH1") != ath1Before)
			{
				problems.add(where + ": the detection ran again, ATH1 went from " + ath1Before
					+ " to " + sent("ATH1"));
			}
		}
		assertTrue("a stall while driving: " + problems, problems.isEmpty());
	}
}
