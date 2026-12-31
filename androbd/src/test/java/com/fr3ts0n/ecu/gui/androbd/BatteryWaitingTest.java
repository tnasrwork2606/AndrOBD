/*
 * Yaris Monitor - the battery rule: how long the app asks a car which does not answer
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.CarReadiness;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * His battery rule, after he found the car awake with its ignition off: the app asked
 * 0100 every two seconds without an end, which could keep the car awake.
 * <p>
 * The rule keys on the state, not on the clock. A car which says nothing keeps b13's
 * recovery for the first two minutes, then it is asked once every ten seconds, and after
 * ten minutes the app stops and closes the connection. A car which refuses is asked every
 * two seconds, then every ten, and never gets a setup restart or a search. The ten minutes
 * are set back only by a good answer of the car.
 */
public class BatteryWaitingTest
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
		ObdProt.readiness().reset();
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
		ObdProt.readiness().reset();
	}

	/** @return how many commands went out in that stretch of the bench clock */
	private int commandsBetween(long fromMs, long toMs)
	{
		List<Long> at = link.sentAt();
		int count = 0;
		for (Long one : at)
		{
			long t = one.longValue();
			if (t >= fromMs && t < toMs)
			{
				count++;
			}
		}
		return count;
	}

	/** @return the setup commands which went out in that stretch */
	private int setupCommandsBetween(long fromMs, long toMs)
	{
		List<String> sent = link.sent();
		List<Long> at = link.sentAt();
		int count = 0;
		for (int i = 0; i < sent.size() && i < at.size(); i++)
		{
			long t = at.get(i).longValue();
			String one = sent.get(i);
			if (t >= fromMs && t < toMs
				&& (one.startsWith("ATZ") || one.startsWith("ATE") || one.startsWith("ATSP")
					|| one.startsWith("ATDP") || one.startsWith("ATH") || one.startsWith("ATS")))
			{
				count++;
			}
		}
		return count;
	}

	/*
	 * What the same bench measured on e160c85f, the code before the battery rule, with
	 * the car asleep (the adapter answers, every answer is NO DATA): 5 s of silence was
	 * 10 commands and live data came back 1.5 s after the car answered; 30 s was 26
	 * commands and 0.5 s; 90 s was 66 commands and 0.5 s; five minutes was 206 commands
	 * and 0.5 s. The first two minutes must still be those numbers.
	 */
	@Test
	public void aMinuteWithTheCarOffKeepsTheOldRecoveryAndComesBackAtOnce()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		assertTrue("the car answers before it is switched off", ObdProt.isCarReady());

		long offAt = clock.now();
		link.noDataFrom(offAt);
		link.advance(60000L);

		assertFalse("the car says nothing", ObdProt.isCarReady());
		assertTrue("it is the silent waiting, not a refusal",
			ObdProt.readiness().isSilent());
		assertFalse("the first two minutes are not the battery limit",
			ObdProt.readiness().hasGivenUp(clock.now()));
		int asked = commandsBetween(offAt, clock.now());
		assertTrue("b13's recovery keeps asking: " + asked, asked >= 40 && asked <= 52);

		// the engine starts
		link.noDataNoMore();
		link.advance(3000L);
		assertTrue("live data is back within three seconds", ObdProt.isCarReady());
	}

	@Test
	public void aSilenceOfFiveThirtyAndNinetySecondsKeepsB13sRecovery()
	{
		long[] silences = {5000L, 30000L, 90000L};
		// the numbers e160c85f produced on this same bench, in the same order
		int[] b13Commands = {10, 26, 66};
		long[] b13BackMs = {1500L, 500L, 500L};
		for (int index = 0; index < silences.length; index++)
		{
			long silence = silences[index];
			// a fresh bench for each, so the three do not build on each other
			setUp();
			prot.setService(ObdProt.OBD_SVC_DATA, true);
			link.advance(5000L);

			long offAt = clock.now();
			link.noDataFrom(offAt);
			link.advance(silence);

			int asked = commandsBetween(offAt, clock.now());
			assertEquals("the same commands as before the battery rule, " + silence
				+ " ms of silence", b13Commands[index], asked);

			link.noDataNoMore();
			long backFrom = clock.now();
			long waited = 0L;
			while (waited < 5000L && ObdProt.getLastLiveAnswerMs() <= backFrom)
			{
				link.advance(500L);
				waited += 500L;
			}
			assertTrue("and live data is back within " + b13BackMs[index] + " ms after "
				+ silence + " ms of silence, it took " + waited,
				ObdProt.getLastLiveAnswerMs() > backFrom && waited <= b13BackMs[index] + 500L);
		}
	}

	@Test
	public void fiveMinutesWithTheCarOffComesBackWithinElevenSeconds()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);

		long offAt = clock.now();
		link.noDataFrom(offAt);
		link.advance(300000L);

		int asked = commandsBetween(offAt + 120000L, clock.now());
		assertTrue("after the first two minutes it is asked once every ten seconds, not "
			+ "the 120 b13 sent in those three minutes: " + asked, asked >= 15 && asked <= 25);

		link.noDataNoMore();
		link.advance(11000L);
		assertTrue("live data is back within eleven seconds", ObdProt.isCarReady());
	}

	@Test
	public void fifteenMinutesOffStopsAtTenAndNothingGoesOutAfterwards()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);

		long offAt = clock.now();
		link.noDataFrom(offAt);
		link.advance(620000L);
		assertTrue("ten minutes with no answer stop the app",
			ObdProt.readiness().hasGivenUp(clock.now()));

		int mark = link.sentCount();
		link.advance(1800000L);
		assertEquals("and not one command in the next thirty minutes",
			mark, link.sentCount());
	}

	@Test
	public void aCarAsleepFromTheStartStopsAtTenMinutesToo()
	{
		// the car answers nothing at all, from before the setup
		link.noDataFrom(START);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		long from = clock.now();
		link.advance(600000L);

		assertTrue("the car never answered, and the waiting began",
			ObdProt.readiness().isSilent() || ObdProt.readiness().hasGivenUp(clock.now()));
		link.advance(20000L);
		assertTrue("it stops ten minutes after the connect",
			ObdProt.readiness().hasGivenUp(clock.now()));

		int mark = link.sentCount();
		link.advance(1800000L);
		assertEquals("nothing goes out afterwards", mark, link.sentCount());
		assertTrue("and something did go out before the stop: " + mark, mark > 0);
	}

	@Test
	public void aRefusedCarIsAskedEveryTwoSecondsThenEveryTenAndStops()
	{
		// his case 2: the car refuses every live request with 7F 01 22
		link.answerFor("0100", "7F0122");
		link.refuseFrom(clock.now());
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		long from = clock.now();

		link.advance(100000L);
		int fast = commandsBetween(from, clock.now());
		assertTrue("about one every two seconds in the first hundred seconds: " + fast,
			fast >= 35 && fast <= 60);

		// the two minutes are counted from the first refusal, so the slow pace starts there
		link.advance(30000L);
		long slowFrom = clock.now();
		link.advance(170000L);
		int slow = commandsBetween(slowFrom, clock.now());
		assertTrue("and one every ten seconds after the first two minutes: " + slow,
			slow >= 14 && slow <= 20);

		assertEquals("the adapter is not set up again for a refusal", 0,
			setupCommandsBetween(from, clock.now()));

		link.advance(400000L);
		assertTrue("ten minutes with no good answer stop it",
			ObdProt.readiness().hasGivenUp(clock.now()));
		int mark = link.sentCount();
		link.advance(600000L);
		assertEquals("and nothing goes out afterwards", mark, link.sentCount());
	}

	@Test
	public void aLinkWhichComesBackDoesNotRestartTheTenMinutes()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);

		long offAt = clock.now();
		link.noDataFrom(offAt);
		link.advance(240000L);
		long waitingSince = ObdProt.readiness().waitingSinceMs();
		assertTrue("the waiting began when the car stopped answering, at " + waitingSince,
			waitingSince >= offAt && waitingSince - offAt <= ElmProt.SILENCE_MS);

		// the link is lost and comes back three times, and the car stays asleep
		for (int i = 0; i < 3; i++)
		{
			prot.noteNoAnswer(clock.now());
			link.advance(60000L);
			assertEquals("the ten minutes are not restarted", waitingSince,
				ObdProt.readiness().waitingSinceMs());
		}
		link.advance(240000L);
		assertTrue("so the stop still comes ten minutes after the last good answer",
			ObdProt.readiness().hasGivenUp(clock.now()));
	}

	@Test
	public void aPageAnswerWhileTheEngineRunsSetsTheTimeBackToZero()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);

		long offAt = clock.now();
		link.noDataFrom(offAt);
		link.advance(500000L);

		// the engine runs again and the car answers a page's request
		link.noDataNoMore();
		link.answerFor("03", "430100");
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		// the next paced attempt is the page's own request, and the car answers it
		link.advance(11000L);

		assertEquals("one good answer sets the ten minutes back to zero", 0L,
			ObdProt.readiness().waitingSinceMs());
		link.advance(600000L);
		assertFalse("so the app does not stop after it",
			ObdProt.readiness().hasGivenUp(clock.now()));
	}

	@Test
	public void aConnectAfterTheStopAsksTheCarAgain()
	{
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);
		link.noDataFrom(clock.now());
		link.advance(610000L);
		assertTrue("the app stopped", ObdProt.readiness().hasGivenUp(clock.now()));
		int mark = link.sentCount();
		link.advance(300000L);
		assertEquals("and asks nothing", mark, link.sentCount());

		// his point 6 after b14: a protocol reset is not his connect, so the stop holds
		prot.reset();
		link.advance(5000L);
		assertEquals("a reset alone asks nothing", mark, link.sentCount());

		// he presses connect: the waiting time starts again from the beginning
		link.noDataNoMore();
		ObdProt.readiness().reset();
		prot.reset();
		link.advance(5000L);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		link.advance(5000L);

		assertTrue("it asks the car again", link.sentCount() > mark);
		assertTrue("and the car answers, so it is ready", ObdProt.isCarReady());
	}
}
