package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * A setup which stops: the adapter goes quiet, or a setup command uses all its
 * retries.
 * <p>
 * The restart waited for a connection which had never had any text at all, so
 * once a single character had arrived it could never restart again: the setup
 * gave up for ever and live data never started. The silence is now counted from
 * the later of the connection and the last text, and a command which used all its
 * retries restarts the setup at once.
 * <p>
 * The decision is the service's own ({@link SetupRestart}), driven here with the
 * same tick order on the bench clock.
 */
public class SetupRestartTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long LIVE_LIMIT_MS = 60000L;

	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
	}

	@After
	public void tearDown()
	{
		ObdProt.setPidDataListener(null);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	/** the silence is counted from the last text, not from the connection */
	@Test(timeout = 60000)
	public void textWhichStopsRestartsTheSetup()
	{
		SetupRestart restart = new SetupRestart();
		long connected = START;
		long lastText = connected + 10_000L;
		assertFalse("ten seconds of silence are not enough",
			restart.shouldRestart(true, false, connected, lastText, lastText + 25_000L));
		assertFalse("and neither are twenty nine",
			restart.shouldRestart(true, false, connected, lastText, lastText + 29_000L));
		assertTrue("thirty seconds after the last text, yes",
			restart.shouldRestart(true, false, connected, lastText, lastText + 30_000L));
		// and never twice within twenty seconds
		restart.onRestart(lastText + 30_000L);
		assertFalse("not again right away", restart.shouldRestart(true, false, connected,
			lastText, lastText + 35_000L));
	}

	/** a command which used all its retries restarts the setup at once */
	@Test(timeout = 60000)
	public void aCommandWhichUsedAllItsRetriesRestartsAtOnce()
	{
		SetupRestart restart = new SetupRestart();
		assertTrue("at once, without waiting for the silence",
			restart.shouldRestartAtOnce(true, false, true, START));
		assertFalse("a finished setup needs nothing",
			restart.shouldRestartAtOnce(true, true, true, START));
		assertFalse("and a link which is down is the reconnect policy's business",
			restart.shouldRestartAtOnce(false, false, true, START));
		restart.onRestart(START);
		assertFalse("still not twice within twenty seconds",
			restart.shouldRestartAtOnce(true, false, true, START + 5_000L));
		assertTrue("twenty seconds later, yes",
			restart.shouldRestartAtOnce(true, false, true, START + 20_000L));
	}

	/** each setup command lost three times in a row: the setup starts again */
	@Test(timeout = 60000)
	public void everySetupCommandSurvivesBeingLostThreeTimes()
	{
		for (String lost : new String[]{"ATZ", "ATE0", "ATL0", "ATSP0", "ATH1"})
		{
			runSetup(lost, 3, 0L);
		}
	}

	/** the adapter goes silent in the middle of the setup, for 25 s and for 60 s */
	@Test(timeout = 60000)
	public void aSetupSurvivesGoingQuietInTheMiddle()
	{
		runSetup(null, 0, 25000L);
		runSetup(null, 0, 60000L);
	}

	/**
	 * The watchdog's restart and the setup rule's restart are the same restart: one
	 * second after the watchdog set the adapter up, the setup rule must not set it
	 * up again, and the silence is counted from the restart.
	 */
	@Test(timeout = 60000)
	public void theWatchdogRestartAndTheSetupRestartAreOne()
	{
		AdapterSetup setup = new AdapterSetup();
		setup.reset();
		setup.onConnected(START);
		// the watchdog asks for the adapter to be set up again
		long watchdogRestart = START + 53000L;
		assertTrue("the watchdog restarts the adapter",
			setup.shouldRestart(watchdogRestart, true, false, true, false));
		setup.onRestart(watchdogRestart);
		// and the setup rule asks one second later, for the same silence
		assertFalse("not a second time",
			setup.shouldRestart(watchdogRestart + 1000L, true, false, false, true));
		assertEquals("the silence is counted from the restart", watchdogRestart,
			setup.connectedSinceMs());
		assertTrue("and the next one is a full pause away",
			setup.shouldRestart(watchdogRestart + 20000L, true, false, false, true));
		// a setup which finished needs nothing
		assertFalse(setup.shouldRestart(watchdogRestart + 60000L, true, true, true, true));
	}

	/**
	 * @param lostCommand a command whose first answers are lost, or null
	 * @param times how many of its answers are lost
	 * @param quietMs how long the adapter says nothing in the middle of the setup
	 */
	private void runSetup(String lostCommand, int times, long quietMs)
	{
		ObdProt.resetAnswerState();
		ElmProt prot = new ElmProt();
		BenchLink link = new BenchLink(prot, clock);
		SetupRestart restart = new SetupRestart();
		if (lostCommand != null)
		{
			link.loseAnswerOf(lostCommand, times);
		}
		prot.reset();
		if (quietMs > 0L)
		{
			// the adapter goes quiet just after the setup started
			link.advance(500L);
			link.silent(true);
			link.advance(quietMs);
			link.silent(false);
		}

		// the service's loop: the tick, then the restart decision
		long waited = 0L;
		long connectedSince = clock.now();
		boolean restarted = false;
		while (prot.getStatus() != ElmProt.STAT.ECU_DETECTED && waited < LIVE_LIMIT_MS)
		{
			link.advance(250L);
			waited += 250L;
			boolean gaveUp = prot.hasSetupCommandGivenUp();
			if (restart.shouldRestart(true, false, connectedSince, ObdProt.getLastRxMs(),
					clock.now())
				|| restart.shouldRestartAtOnce(true, false, gaveUp, clock.now()))
			{
				restart.onRestart(clock.now());
				prot.clearSetupCommandGaveUp();
				prot.reset();
				connectedSince = clock.now();
				restarted = true;
			}
		}
		assertEquals("the setup finished (lost " + lostCommand + " " + times + " times, quiet "
			+ quietMs + " ms)", ElmProt.STAT.ECU_DETECTED, prot.getStatus());

		prot.setService(ObdProt.OBD_SVC_DATA, false);
		int live = link.liveAnswers();
		waited = 0L;
		while (link.liveAnswers() == live && waited < LIVE_LIMIT_MS)
		{
			link.advance(250L);
			waited += 250L;
		}
		assertTrue("live data started (lost " + lostCommand + " " + times + " times, quiet "
			+ quietMs + " ms)", link.liveAnswers() > live);
		if (quietMs >= 60000L)
		{
			assertTrue("a minute of silence restarted the setup", restarted);
		}
	}
}
