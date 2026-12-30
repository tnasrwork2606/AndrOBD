package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.CarReadiness;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Connecting before the ignition is on.
 * <p>
 * This is normal use: the adapter answers the AT commands, and the search for the
 * car fails until the ignition comes on. The setup used to end there, with a
 * status of disconnected, so the car which answered a moment later was never
 * read and live data never started.
 * <p>
 * The setup now stays waiting and asks again every few seconds, so the car is
 * read as soon as it answers. Everything runs on the bench clock.
 */
public class CarOffTest
{
	private static final long START = 1_700_000_000_000L;

	/** the answers a car which is not there gives, as an ELM327 reports them */
	private static final String[] CAR_OFF_ANSWERS = {
		"UNABLE TO CONNECT",
		"BUS INIT: ...ERROR",
		"NO DATA",
		"CAN ERROR",
	};

	/** live data has to start within this of the first normal answer */
	private static final long LIVE_LIMIT_MS = 10000L;

	private BenchLink.MutableClock clock;
	private ServiceSupervisor supervisor;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		supervisor = new ServiceSupervisor();
	}

	@After
	public void tearDown()
	{
		ObdProt.setPidDataListener(null);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	/** the ignition is off for five seconds */
	@Test(timeout = 60000)
	public void theIgnitionComesOnAfterFiveSeconds()
	{
		runCarOff("UNABLE TO CONNECT", 5000L);
	}

	/** fifteen seconds, the case he measured at 15.8 s */
	@Test(timeout = 60000)
	public void theIgnitionComesOnAfterFifteenSeconds()
	{
		runCarOff("UNABLE TO CONNECT", 15000L);
	}

	/** forty five seconds */
	@Test(timeout = 60000)
	public void theIgnitionComesOnAfterFortyFiveSeconds()
	{
		runCarOff("UNABLE TO CONNECT", 45000L);
	}

	/** three minutes, long enough that a pause between the retries matters */
	@Test(timeout = 60000)
	public void theIgnitionComesOnAfterThreeMinutes()
	{
		runCarOff("UNABLE TO CONNECT", 180000L);
	}

	/** every answer a car which is not there gives */
	@Test(timeout = 60000)
	public void everyCarOffAnswerIsSurvived()
	{
		for (String answer : CAR_OFF_ANSWERS)
		{
			runCarOff(answer, 15000L);
		}
	}

	/** the ignition is off for a minute in the middle of a trip */
	@Test(timeout = 60000)
	public void aTripSurvivesTheIgnitionGoingOffForAMinute()
	{
		ElmProt prot = new ElmProt();
		BenchLink link = new BenchLink(prot, clock);
		link.driveWith(supervisor);
		link.answerWithHeaders(true);
		prot.reset();
		link.advance(20000L);
		// the setup finished: the ECU was found, and live data may already have
		// started, which is the step after it
		assertTrue("the setup finished, status " + prot.getStatus(),
			prot.getStatus() == ElmProt.STAT.ECU_DETECTED
				|| prot.getStatus() == ElmProt.STAT.CONNECTED);

		long waited = 0L;
		int before = link.liveAnswers();
		while (link.liveAnswers() < before + 2 && waited < 20000L)
		{
			link.advance(250L);
			waited += 250L;
		}
		assertTrue("live data flows before the ignition goes off",
			link.liveAnswers() >= before + 2);

		// the ignition goes off for a minute
		link.carOff("UNABLE TO CONNECT", link.now() + 60000L);
		link.advance(60000L);
		// and comes back on
		int live = link.liveAnswers();
		waited = 0L;
		while (link.liveAnswers() == live && waited < 30000L)
		{
			link.advance(250L);
			waited += 250L;
		}
		assertTrue("live data came back after the ignition, it took " + waited + " ms",
			link.liveAnswers() > live);
	}

	/** the whole case: the car is off, then answers */
	private void runCarOff(String answer, long offMs)
	{
		ObdProt.resetAnswerState();
		ElmProt prot = new ElmProt();
		BenchLink link = new BenchLink(prot, clock);
		link.driveWith(supervisor);
		link.answerWithHeaders(true);
		long until = clock.now() + offMs;
		link.carOff(answer, until);
		prot.reset();
		// the setup runs while the car is off
		link.advance(offMs);
		assertTrue("the setup is still waiting for the car, not disconnected",
			prot.getStatus() != ElmProt.STAT.DISCONNECTED);

		// the car answers from here on
		int live = link.liveAnswers();
		long waited = 0L;
		/* his battery rule after b14: after the first two minutes of a car which says
		   nothing, it is asked once every ten seconds instead of every few, so the answer
		   may take up to eleven seconds to bring the live data back; inside the first two
		   minutes the old recovery runs and the ten second limit stays */
		long limitMs = offMs > CarReadiness.FAST_WAIT_MS ? 11000L : LIVE_LIMIT_MS;
		while (link.liveAnswers() == live && waited < limitMs)
		{
			link.advance(250L);
			waited += 250L;
		}
		assertTrue("live data started within " + (limitMs / 1000) + " s of the first "
			+ "normal answer, '" + answer + "' off for " + offMs + " ms; it took " + waited
			+ " ms", link.liveAnswers() > live);
		assertTrue("and the setup finished",
			prot.getStatus() == ElmProt.STAT.ECU_DETECTED
				|| prot.getStatus() == ElmProt.STAT.CONNECTED);
	}
}
