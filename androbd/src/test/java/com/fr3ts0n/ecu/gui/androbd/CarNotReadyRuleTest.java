/*
 * Yaris Monitor - a quiet car is a stall, not an engine which is off
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.CarReadiness;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * His point 5 after b14: "A stall while driving is treated as engine off." Five seconds of
 * silence made the car not ready, and the recovery ran only while the car was ready, so the
 * watchdog, the stall log and "Reconnecting data" never ran and the cockpit said "Car not
 * ready. Start the engine" while he was driving. The first two minutes of silence after good
 * answers are b13's recovery in full.
 */
public class CarNotReadyRuleTest
{
	private static final long START = 1_700_000_000_000L;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
		PollPlanner.setEnabled(false);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.readiness().reset();
		ObdProt.resetAnswerState();
	}

	private CarReadiness readiness()
	{
		return ObdProt.readiness();
	}

	@Test
	public void aCarWhichAnswersIsReadyAndRecovers()
	{
		readiness().onGoodAnswer(START);
		assertTrue("the recovery runs", CarNotReadyRule.recoveryRuns(START + 1000L));
		assertFalse("and nothing says the engine is off",
			CarNotReadyRule.saysStartTheEngine(START + 1000L));
	}

	@Test
	public void theFirstTwoMinutesOfSilenceAreB13sRecovery()
	{
		readiness().onGoodAnswer(START);
		readiness().onNoAnswer(START + 5000L);

		assertTrue("the recovery still runs ten seconds into the silence",
			CarNotReadyRule.recoveryRuns(START + 15_000L));
		assertFalse("and the pages do not say the engine is off",
			CarNotReadyRule.saysStartTheEngine(START + 15_000L));

		assertTrue("it runs for the whole two minutes",
			CarNotReadyRule.recoveryRuns(START + 5000L + CarReadiness.FAST_WAIT_MS - 1L));

		assertFalse("after them the car is asleep, not stalled",
			CarNotReadyRule.recoveryRuns(START + 5000L + CarReadiness.FAST_WAIT_MS + 1L));
		assertTrue("and the pages say so",
			CarNotReadyRule.saysStartTheEngine(
				START + 5000L + CarReadiness.FAST_WAIT_MS + 1L));
	}

	@Test
	public void aRefusalSaysStartTheEngineAtOnce()
	{
		readiness().onGoodAnswer(START);
		readiness().onMaskRefused(START + 5000L);
		assertTrue("a car which refuses is awake and says no",
			CarNotReadyRule.saysStartTheEngine(START + 6000L));
		assertFalse("so the stall recovery is not what is needed",
			CarNotReadyRule.recoveryRuns(START + 6000L));
	}

	@Test
	public void aCarWhichNeverAnsweredSaysStartTheEngine()
	{
		readiness().onNoAnswer(START);
		assertTrue("it never answered in this connection",
			CarNotReadyRule.saysStartTheEngine(START + 1000L));
		assertFalse("so there is no stall to recover",
			CarNotReadyRule.recoveryRuns(START + 1000L));
	}

	/**
	 * His other requirement: the test has to include an adapter which gives no prompt at all.
	 * The car answers, then the adapter goes completely quiet - nothing at all comes back - and
	 * the state follows his rule.
	 */
	@Test
	public void anAdapterWhichGivesNoPromptAtAllIsAStallFirst()
	{
		BenchLink.MutableClock clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		ElmProt prot = new ElmProt();
		BenchLink link = new BenchLink(prot, clock);
		try
		{
			prot.reset();
			link.answerFor("0100", "4100BE3FA813");
			link.answerFor("010C", "410C1AF8");
			prot.sendCommand(ElmProt.CMD.GETPROT, 0);
			link.advance(5000L);
			prot.setService(ObdProt.OBD_SVC_DATA, true);
			link.advance(5000L);
			assertTrue("the car answered", ObdProt.readiness().hasHadGoodAnswer());

			// the adapter stops answering anything at all, prompt included
			link.silentFrom(clock.now());
			link.advance(20_000L);
			assertTrue("twenty seconds of silence are a stall", CarNotReadyRule.recoveryRuns(
				clock.now()));
			assertFalse("not an engine which is off",
				CarNotReadyRule.saysStartTheEngine(clock.now()));

			link.advance(CarReadiness.FAST_WAIT_MS);
			assertFalse("and after the two minutes the recovery is over",
				CarNotReadyRule.recoveryRuns(clock.now()));
			assertTrue("and the pages say the engine is off",
				CarNotReadyRule.saysStartTheEngine(clock.now()));
		}
		finally
		{
			ObdProt.setClock(null);
		}
	}

	/**
	 * The page itself, with a car which answered and then went quiet: it must not tell him to
	 * start the engine while b13's recovery is still running.
	 */
	@Test
	public void theCodesPageDoesNotTellHimToStartTheEngineDuringAStall()
	{
		BenchLink.MutableClock clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		try
		{
			readiness().onGoodAnswer(START);
			readiness().onNoAnswer(START + 5000L);
			clock.nowMs = START + 15_000L;

			CodePage.Read read = new CodePage.Read();
			read.codeCount = 0;
			java.util.List<String> lines = CodePage.header(read);
			assertFalse("a stall of ten seconds is not an engine which is off: " + lines,
				lines.contains(CarNotReadyText.MESSAGE));

			clock.nowMs = START + 5000L + CarReadiness.FAST_WAIT_MS + 1L;
			java.util.List<String> later = CodePage.header(read);
			assertTrue("after the two minutes the page says the car is asleep: " + later,
				later.contains(CarNotReadyText.MESSAGE));
		}
		finally
		{
			ObdProt.setClock(null);
		}
	}

	/** the recovery itself, in the place which runs it */
	@Test
	public void theServiceRunsTheRecoveryForAQuietCar() throws IOException
	{
		String service = read("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/TripService.java");
		assertTrue("the service asks the rule, not only whether the car is ready",
			service.contains("CarNotReadyRule.recoveryRuns(now)"));
		assertTrue("and the watchdog is inside that block",
			service.indexOf("CarNotReadyRule.recoveryRuns(now)")
				< service.indexOf("watchTheAnswers(linkUp, adapterReady, service, now)"));
	}

	/** and the pages ask the same rule, so a quiet car is not told to start the engine */
	@Test
	public void thePagesAskTheSameRule() throws IOException
	{
		for (String page : new String[]{"CodePage", "FreezeFramePage", "CockpitViewBase"})
		{
			String source = read("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/"
				+ page + ".java");
			assertTrue(page + " asks the rule", source.contains(
				"CarNotReadyRule.saysStartTheEngine("));
			assertFalse(page + " does not decide by the readiness alone",
				source.contains("!ObdProt.isCarReady()"));
		}
	}

	private static String read(String path) throws IOException
	{
		File file = new File(path);
		if (!file.exists())
		{
			file = new File("../" + path);
		}
		assertTrue("the file is there: " + file.getAbsolutePath(), file.exists());
		return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
	}
}
