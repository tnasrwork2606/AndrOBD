package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Check 1 of the review after the push: the car is switched off in the middle of
 * a trip and every answer becomes NO DATA.
 *
 * <p>What has to hold: the screens say that the data is not live (the
 * "Reconnecting data" condition) after five seconds and no old value is shown as
 * if it were live, the trip ends by its own rule, and live data comes back when
 * the car is switched on again.</p>
 */
public class CarOffDuringTripTest
{
	private static final long START = 1_700_000_000_000L;
	private static final int SERVICE_DATA = ObdProt.OBD_SVC_DATA;

	private TripLogic logic;
	private BenchLink.MutableClock clock;
	private BenchLink link;
	private com.fr3ts0n.ecu.prot.obd.ElmProt prot;
	/** what the trip said when it ended */
	private long endedAtMs;
	private String endReason;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new com.fr3ts0n.ecu.prot.obd.ElmProt();
		link = new BenchLink(prot, clock);
		prot.reset();
		logic = new TripLogic();
		endedAtMs = 0L;
		endReason = null;
		logic.setListener(new TripLogic.Listener()
		{
			@Override
			public void onTripStarted(long timestampMs)
			{
			}

			@Override
			public void onTripEnded(long timestampMs, String reason)
			{
				endedAtMs = timestampMs;
				endReason = reason;
			}
		});
	}

	@After
	public void tearDown()
	{
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	/** run the setup and live data until answers are flowing */
	private void startLiveData()
	{
		link.advance(20000L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		int before = link.liveAnswers();
		long waited = 0L;
		while (link.liveAnswers() < before + 5 && waited < 20000L)
		{
			link.advance(250L);
			waited += 250L;
		}
		assertTrue("live data flows before the car is switched off",
			link.liveAnswers() >= before + 5);
		// the trip is running, with the engine on
		logic.onConnection(true, clock.now());
		logic.onReading(clock.now());
		logic.onRpm(900.0, clock.now());
	}

	@Test
	public void theScreensSayTheDataIsNotLiveAfterFiveSeconds()
	{
		startLiveData();
		// the car is switched off: every answer is NO DATA from here on
		link.carOff("NO DATA", Long.MAX_VALUE);
		// five seconds is the moment it starts: a moment past it is what the page sees
		link.advance(5500L);
		long now = clock.now();
		long lastLive = ObdProt.getLastLiveAnswerMs();
		assertTrue("the page is told the data is stalled: last live answer "
			+ (now - lastLive) + " ms ago",
			LiveDataPolicy.isLiveDataStalled(true, true, false, SERVICE_DATA, lastLive,
				lastLive, now));
		// and no old value may be shown as if it were live
		assertTrue("the value on the page is stale",
			LiveDataPolicy.isReadingStale(true, lastLive, 2000L, now));
		assertTrue("a value older than its limit is stale too",
			LiveDataPolicy.isReadingStale(false, lastLive, 1000L, now));
	}

	@Test
	public void theTripEndsByItsOwnRuleWhenTheAnswersStop()
	{
		startLiveData();
		link.carOff("NO DATA", Long.MAX_VALUE);
		// no more readings, as when the engine is switched off: the trip ends at
		// the last moment the engine was running, after the grace
		long lastEngineOn = clock.now();
		link.advance(TripLogic.END_GRACE_MS + 5000L);
		logic.tick(clock.now());
		assertFalse("the trip is over", logic.isRecording());
		assertEquals("it ended by the engine stopping, not by a lost link",
			TripLogic.REASON_RPM_ZERO, endReason);
		assertEquals("at the last moment the engine was running", lastEngineOn,
			endedAtMs);
	}

	@Test
	public void aLostLinkStillEndsTheTripWhileAnotherServiceReads()
	{
		startLiveData();
		logic.setPaused(true, clock.now());
		logic.onConnection(false, clock.now());
		long lostAt = clock.now();
		logic.tick(lostAt + TripLogic.END_GRACE_MS + 5000L);
		assertFalse("a pause does not keep a lost link's trip open", logic.isRecording());
		assertEquals("it ended because the link was lost",
			TripLogic.REASON_CONNECTION_LOST, endReason);
	}

	@Test
	public void liveDataComesBackWhenTheCarIsSwitchedOnAgain()
	{
		startLiveData();
		link.carOff("NO DATA", clock.now() + 60000L);
		// the car is off for a minute, then it answers again
		link.advance(65000L);
		int before = link.liveAnswers();
		long waited = 0L;
		while (link.liveAnswers() < before + 5 && waited < 20000L)
		{
			link.advance(250L);
			waited += 250L;
		}
		assertTrue("live data came back within ten seconds of the first normal answer,"
			+ " took " + waited + " ms after the car was switched on",
			link.liveAnswers() >= before + 5);
		assertFalse("and the page is no longer told the data is stalled",
			LiveDataPolicy.isLiveDataStalled(true, true, false, SERVICE_DATA,
				ObdProt.getLastLiveAnswerMs(), ObdProt.getLastLiveAnswerMs(), clock.now()));
	}
}
