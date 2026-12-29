package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * Trip start and end rules, including the two minute grace after a disconnect.
 */
public class TripLogicTest
{
	private static final long GRACE = TripLogic.END_GRACE_MS;

	private TripLogic logic;
	private long started;
	private long ended;
	private String endReason;

	@Before
	public void setUp()
	{
		logic = new TripLogic();
		started = 0;
		ended = 0;
		endReason = null;
		logic.setListener(new TripLogic.Listener()
		{
			@Override
			public void onTripStarted(long timestampMs)
			{
				started = timestampMs;
			}

			@Override
			public void onTripEnded(long timestampMs, String reason)
			{
				ended = timestampMs;
				endReason = reason;
			}
		});
	}

	@Test
	public void noTripWhileEngineIsOff()
	{
		logic.onRpm(0.0, 1000L);
		logic.tick(1000L + GRACE + 1L);
		assertFalse(logic.isRecording());
		assertEquals(0L, started);
	}

	@Test
	public void tripStartsWhenRpmRises()
	{
		logic.onRpm(0.0, 1000L);
		logic.onRpm(820.0, 2000L);
		assertTrue(logic.isRecording());
		assertEquals(2000L, started);
		assertEquals(2000L, logic.getTripStartMs());
	}

	@Test
	public void tripEndsAfterTwoMinutesOfNoEngine()
	{
		logic.onRpm(820.0, 1000L);
		logic.onRpm(0.0, 2000L);
		logic.tick(2000L + GRACE - 1000L);
		assertTrue(logic.isRecording());
		logic.tick(2000L + GRACE + 1L);
		assertFalse(logic.isRecording());
		assertEquals(TripLogic.REASON_RPM_ZERO, endReason);
	}

	@Test
	public void shortDisconnectDoesNotSplitTheTrip()
	{
		logic.onRpm(820.0, 1000L);
		logic.onConnection(false, 2000L);
		assertTrue(logic.isRecording());
		logic.onConnection(true, 32000L);
		logic.onRpm(900.0, 33000L);
		assertTrue(logic.isRecording());
		assertEquals(1000L, started);
		assertEquals(0L, ended);
	}

	@Test
	public void longDisconnectEndsTheTrip()
	{
		logic.onRpm(820.0, 1000L);
		logic.onConnection(false, 2000L);
		logic.tick(2000L + GRACE + 1L);
		assertFalse(logic.isRecording());
		assertEquals(TripLogic.REASON_CONNECTION_LOST, endReason);
	}

	@Test
	public void engineRestartWithinGraceKeepsTheTrip()
	{
		logic.onRpm(820.0, 1000L);
		logic.onRpm(0.0, 2000L);
		logic.tick(2000L + GRACE - 5000L);
		logic.onRpm(800.0, 2000L + GRACE - 4000L);
		logic.tick(2000L + GRACE + 5000L);
		assertTrue(logic.isRecording());
		assertEquals(0L, ended);
	}

	@Test
	public void newTripStartsAfterThePreviousOneEnded()
	{
		logic.onRpm(820.0, 1000L);
		logic.onRpm(0.0, 2000L);
		logic.tick(2000L + GRACE + 1L);
		assertFalse(logic.isRecording());
		logic.onRpm(800.0, 100000L);
		assertTrue(logic.isRecording());
		assertEquals(100000L, started);
	}

	@Test
	public void tripEndsAtTheLastEngineOnReadingNotAfterTheGrace()
	{
		// the engine stops at second 600, the grace ends at 721
		logic.onRpm(900.0, 1000L);
		logic.onRpm(850.0, 600000L);
		logic.onRpm(0.0, 601000L);
		logic.tick(721000L);
		assertFalse(logic.isRecording());
		assertEquals(600000L, ended);
		assertEquals(TripLogic.REASON_RPM_ZERO, endReason);
	}

	@Test
	public void aLostConnectionEndsAtTheLastReading()
	{
		logic.onRpm(900.0, 1000L);
		logic.onReading(300000L);
		logic.onConnection(false, 301000L);
		logic.tick(301000L + GRACE + 1L);
		assertFalse(logic.isRecording());
		assertEquals(300000L, ended);
		assertEquals(TripLogic.REASON_CONNECTION_LOST, endReason);
	}

	/** reading fault codes pauses the readings: it must not close the trip */
	@Test
	public void anotherServicePausesTheTripInsteadOfEndingIt()
	{
		logic.onRpm(900.0, 1000L);
		logic.onRpm(850.0, 600000L);
		// fault codes are read from second 601 and take one minute
		logic.setPaused(true, 601000L);
		for (long t = 601000L; t <= 661000L; t += 1000L)
		{
			logic.tick(t);
		}
		assertTrue(logic.isRecording());
		assertEquals(0L, ended);
		// live data comes back and the engine is off: the grace starts from there
		logic.setPaused(false, 661000L);
		logic.tick(661000L + GRACE + 1000L);
		assertFalse(logic.isRecording());
		// the end time is the last engine-on reading, moved past the pause
		assertEquals(600000L + 60000L, ended);
	}

	@Test
	public void thePausedTimeIsNotCountedInTheTrip()
	{
		logic.onRpm(900.0, 1000L);
		logic.onRpm(900.0, 60000L);
		long startedAt = logic.getTripStartMs();
		logic.setPaused(true, 61000L);
		logic.setPaused(false, 121000L);
		assertEquals(startedAt + 60000L, logic.getTripStartMs());
		assertTrue(logic.isRecording());
	}

	@Test
	public void stoppingByUserEndsTheTripImmediately()
	{
		logic.onRpm(820.0, 1000L);
		logic.endNow(5000L, TripLogic.REASON_STOPPED_BY_USER);
		assertFalse(logic.isRecording());
		assertEquals(TripLogic.REASON_STOPPED_BY_USER, endReason);
		assertEquals(5000L, ended);
	}

	@Test
	public void aPauseDoesNotStopALostConnectionFromEndingTheTrip()
	{
		logic.onRpm(0.0, 1000L);
		logic.onRpm(820.0, 2000L);
		logic.onConnection(false, 10000L);
		logic.setPaused(true, 10000L);
		logic.tick(10000L + GRACE + 1L);
		assertFalse(logic.isRecording());
		assertEquals(TripLogic.REASON_CONNECTION_LOST, endReason);
		assertEquals(2000L, ended);
	}

	@Test
	public void aPauseNeverLastsLongerThanTheGrace()
	{
		logic.onRpm(820.0, 2000L);
		logic.setPaused(true, 3000L);
		assertTrue(logic.isPaused());
		logic.tick(3000L + GRACE + 1L);
		assertFalse("the pause is capped", logic.isPaused());
		assertTrue(logic.isRecording());
	}

	/**
	 * His K8 follow-up: while another page is open the trip waits. The wait is a
	 * gap in the readings and nothing else - the trip does not end inside it and
	 * the paused time is not counted in it. A page left open longer than the grace
	 * is closed at the grace, and the trip then follows its own engine-off rule, so
	 * nothing is invented to fill the gap either.
	 */
	@Test
	public void aPauseLeavesAGapAndIsNotCountedInTheTrip()
	{
		logic.onRpm(820.0, 1000L);
		assertTrue(logic.isRecording());
		long tripStart = logic.getTripStartMs();

		logic.setPaused(true, 5000L);
		assertTrue(logic.isPaused());
		assertTrue("the trip waits, it does not end", logic.isRecording());
		logic.tick(5000L + GRACE - 1L);
		assertTrue("still inside the grace", logic.isRecording());
		assertEquals("no new trip is started", tripStart, logic.getTripStartMs());
		assertEquals("and none ended", 0L, ended);

		// a pause never lasts longer than the grace: it is closed there, and the
		// trip then follows its own rules. What this test fixes is the pause itself:
		// inside the grace nothing ends and nothing is invented to fill the gap.
		logic.setPaused(false, 5000L + GRACE - 1L);
		assertFalse(logic.isPaused());
		assertTrue("and it is the same trip", logic.isRecording());
		assertEquals("no trip ended", 0L, ended);
	}
}
