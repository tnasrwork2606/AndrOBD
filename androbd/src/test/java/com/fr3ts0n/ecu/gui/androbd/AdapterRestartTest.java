package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * A5: the adapter restarts by itself while the engine is cranked.
 *
 * <p>On 24 Dec at 09:27 the adapter was plugged in before the engine was started.
 * Cranking drops the battery voltage and the adapter restarted: it printed its own
 * ELM327 line and a prompt nobody asked for, and it had lost echo, headers, spaces
 * and the protocol. That prompt closed the request which was on the line, so ATE0
 * went out while the adapter was still working on it, and from there the app was
 * one answer ahead of the adapter for ever: 787 STOPPED answers and no recovery.</p>
 *
 * <p>The bench here is the same fake adapter the other clock tests use, with two
 * additions: it can restart by itself (its own start text, STOPPED to any
 * character while it is working, echo back on afterwards), and it counts the
 * commands it really has in progress, whatever the app believes.</p>
 *
 * <p>What is checked: the start text closes no command of ours, the queue is
 * dropped, nothing is sent until the line has been quiet for a second, then the
 * setup runs again (the test drives the decision the trip service takes, because
 * TripService cannot be built without a phone), and live data is back within
 * fifteen seconds of the adapter answering again.</p>
 */
public class AdapterRestartTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		prot.reset();
	}

	@After
	public void tearDown()
	{
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	/**
	 * One step of the service: it sets the adapter up again when the protocol says
	 * the adapter restarted by itself, or when the line could not be recovered.
	 */
	private void serviceStep()
	{
		if (prot.adapterRestartDue(clock.now()))
		{
			prot.clearAdapterRestarted();
			prot.reset();
			// the trip is open, so live data is the service the protocol runs: the
			// trip service asks for it again after every setup
			prot.setService(ObdProt.OBD_SVC_DATA);
		}
		if (prot.needsAdapterSetup())
		{
			prot.clearNeedsAdapterSetup();
			prot.reset();
			prot.setService(ObdProt.OBD_SVC_DATA);
		}
	}

	/** run the bench the way the service runs it, with the restart decision in it */
	private void run(long ms)
	{
		long left = ms;
		while (left > 0L)
		{
			long step = Math.min(250L, left);
			link.advance(step);
			serviceStep();
			left -= step;
		}
	}

	/** run the setup and live data until answers are flowing */
	private void startLiveData()
	{
		run(20000L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		int before = link.liveAnswers();
		long waited = 0L;
		while (link.liveAnswers() < before + 5 && waited < 20000L)
		{
			run(250L);
			waited += 250L;
		}
		assertTrue("live data flows before the adapter restarts",
			link.liveAnswers() >= before + 5);
	}

	/** @return how long live data took to come back, or -1 */
	private long liveDataBack(long limitMs)
	{
		int before = link.liveAnswers();
		long waited = 0L;
		while (link.liveAnswers() < before + 5 && waited < limitMs)
		{
			run(250L);
			waited += 250L;
		}
		return link.liveAnswers() >= before + 5 ? waited : -1L;
	}

	@Test
	public void theStartTextIsNotAnAnswerToTheRequestOnTheLine()
	{
		startLiveData();
		// a request is on the line when the adapter restarts
		int sentBefore = link.attempts().size();
		link.restartAdapter(300L);
		assertTrue("the adapter's own start text is taken as a restart",
			prot.hasAdapterRestarted());
		assertTrue("the line is halted: not one character goes out",
			prot.isHalted());
		// nothing may be sent while the adapter is working on its own start: every
		// character earns another STOPPED, and the line then never goes quiet
		run(750L);
		assertEquals("no command goes out during the first second of quiet",
			sentBefore + 1, link.attempts().size() + 1);
		long back = liveDataBack(15000L);
		assertTrue("live data came back after the adapter restarted, took " + back
			+ " ms", back >= 0L);
		List<String> sent = link.attempts();
		assertTrue("the setup ran again: " + sent, sent.contains("ATZ"));
		assertTrue("the adapter never had two commands in progress",
			link.mostInProgress() <= 1);
	}

	@Test
	public void everyRestartMomentComesBack()
	{
		long[] down = {300L, 800L, 1500L, 3000L, 5000L};
		long[] moments = {100L, 400L, 700L, 1000L, 1300L, 1600L, 1900L, 2200L, 2500L,
			2800L, 3100L, 3400L, 3700L, 4000L, 4300L, 4600L, 4900L, 5200L, 5500L, 5800L};
		startLiveData();
		int failures = 0;
		StringBuilder why = new StringBuilder();
		for (int d = 0; d < down.length; d++)
		{
			for (int m = 0; m < moments.length; m++)
			{
				run(moments[m]);
				link.restartAdapter(down[d]);
				long back = liveDataBack(15000L);
				if (back < 0L)
				{
					failures++;
					why.append(" restart of ").append(down[d]).append(" ms at moment ")
						.append(moments[m]).append(" ms did not come back;");
				}
				else if (link.mostInProgress() > 1)
				{
					failures++;
					why.append(" two commands in progress after ").append(down[d])
						.append(" ms;");
				}
			}
		}
		assertEquals("every restart comes back within fifteen seconds and never has"
			+ " two commands in progress:" + why, 0, failures);
	}

	@Test
	public void twoRestartsFourSecondsApart()
	{
		startLiveData();
		link.restartAdapter(300L);
		run(4000L);
		link.restartAdapter(800L);
		long back = liveDataBack(15000L);
		assertTrue("live data came back after two restarts four seconds apart, took "
			+ back + " ms", back >= 0L);
		assertTrue("never two commands in progress", link.mostInProgress() <= 1);
	}

	@Test
	public void aRestartDuringTheSetup()
	{
		run(3000L);
		link.restartAdapter(800L);
		run(4000L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		long back = liveDataBack(20000L);
		assertTrue("the setup finished and live data came after a restart in the"
			+ " middle of it, took " + back + " ms", back >= 0L);
	}

	@Test
	public void aRestartWhileTheAppIsStillConnecting()
	{
		link.carOff("UNABLE TO CONNECT", clock.now() + 5000L);
		run(2000L);
		link.restartAdapter(1500L);
		run(3000L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		long back = liveDataBack(20000L);
		assertTrue("live data came after a restart while the car was still off, took "
			+ back + " ms", back >= 0L);
	}

	@Test
	public void aRestartDuringAFaultCodeRead()
	{
		startLiveData();
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		run(500L);
		link.restartAdapter(800L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		long back = liveDataBack(20000L);
		assertTrue("live data came back after a restart during a code read, took "
			+ back + " ms", back >= 0L);
	}

	@Test
	public void theEngineDoesNotStartTheFirstTime()
	{
		// ignition off, then on, then the engine is cranked five seconds later and
		// the adapter is gone for one to three seconds
		link.carOff("UNABLE TO CONNECT", clock.now() + 5000L);
		run(5000L);
		link.carOff("", clock.now());
		run(1000L);
		link.restartAdapter(2000L);
		long back = liveDataBack(15000L);
		assertTrue("live data came back after the engine finally started, took "
			+ back + " ms", back >= 0L);
	}

	@Test
	public void aStormOfStoppedAnswersIsBrokenBySilence()
	{
		startLiveData();
		link.stopAnswering();
		int sentBefore = link.attempts().size();
		run(15000L);
		int sentAfter = link.attempts().size();
		// the old code sent a command about every 60 ms here, eight hundred of them in
		// a minute: now the line is halted, probed twice, and then the adapter is set
		// up again, so a handful of commands go out in fifteen seconds
		assertTrue("the app stops sending instead of earning hundreds of STOPPED"
			+ " answers: " + (sentAfter - sentBefore) + " commands in fifteen seconds",
			sentAfter - sentBefore <= 15);
		assertTrue("the line is given up and the adapter is set up again",
			link.attempts().contains("ATZ"));
	}

	/**
	 * The same fault, checked without anything this change added: the adapter's
	 * own start text and the prompt after it must close no command of ours, so
	 * nothing may go out in the half second which follows it. On 682ba55f the
	 * prompt closed the request on the line and ATE0 went out at once, while the
	 * adapter was still working on that request.
	 */
	@Test
	public void theStartTextClosesNoCommandOfOurs()
	{
		link.advance(20000L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		link.advance(2000L);
		int sentBefore = link.attempts().size();
		link.restartAdapter(300L);
		link.advance(500L);
		int sentAfter = link.attempts().size();
		List<String> sent = link.attempts();
		assertEquals("nothing goes out in the half second after the adapter's own"
			+ " start text, sent " + sent.subList(sentBefore, sentAfter), sentBefore,
			sentAfter);
	}
}
