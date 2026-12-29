package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * When the recorder keeps live data running, when it waits for another service
 * and when the trip waits with it.
 */
public class ServiceSupervisorTest
{
	private static final long LIMIT = LiveDataPolicy.OTHER_SERVICE_LIMIT_MS;

	private ServiceSupervisor supervisor;
	private long now;

	@Before
	public void setUp()
	{
		supervisor = new ServiceSupervisor();
		now = 1_000_000L;
	}

	/** a step with the live data proof coming from the protocol only */
	private ServiceSupervisor.Step step(int service, boolean queueEmpty, boolean answerComplete,
	                                    boolean adapterReady, boolean linkUp, boolean tripOpen)
	{
		return supervisor.update(service, queueEmpty, answerComplete, adapterReady, 0L,
			linkUp, tripOpen, now);
	}

	@Test
	public void liveDataStartsWhenTheAdapterIsReady()
	{
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_NONE, true, true, true, true, false);
		assertTrue(step.startLiveData);
		assertFalse(step.pause);
	}

	@Test
	public void liveDataIsNotAskedForBeforeTheAdapterIsReady()
	{
		// after a reconnect the service is none while the adapter sets itself up
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_NONE, true, true, false, true, false);
		assertFalse(step.startLiveData);
		assertFalse(step.pause);
	}

	@Test
	public void liveDataIsNotAskedForTwice()
	{
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_DATA, true, true, true, true, true);
		assertFalse(step.startLiveData);
		assertFalse(step.pause);
	}

	@Test
	public void nothingIsAskedForWithoutAConnection()
	{
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_NONE, true, true, true, false, false);
		assertFalse(step.startLiveData);
	}

	@Test
	public void faultCodesPauseTheTripWhileTheyAreRead()
	{
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true);
		assertTrue(step.pause);
		assertFalse(step.startLiveData);
	}

	@Test
	public void anEmptyQueueIsNotTheEndWhileTheLastAnswerIsMissing()
	{
		step(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true);
		now += 1000L;
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_READ_CODES, true, false, true, true, true);
		assertTrue(step.pause);
		assertFalse(step.startLiveData);
	}

	@Test
	public void theCodesAreOverWhenTheLastAnswerArrived()
	{
		step(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true);
		now += 1000L;
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_READ_CODES, true, true, true, true, true);
		assertFalse(step.pause);
		assertTrue(step.startLiveData);
	}

	@Test
	public void aStuckCodeReadIsOverAfterTheLimit()
	{
		step(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true);
		now += LIMIT;
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true);
		assertFalse(step.pause);
		assertTrue(step.startLiveData);
	}

	@Test
	public void aUserScreenGivesLiveDataBackWhenItIsDone()
	{
		/* His K8 follow-up changed this: a page which reads values used to stay open
		   for ever without a trip. It now gives the live data back ten seconds after
		   its last new value, or as soon as it has read everything once. */
		// freeze frame never fills the queue: an empty queue means nothing there
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_FREEZEFRAME, true, true, true, true, false);
		assertTrue(step.pause);
		assertFalse(step.startLiveData);

		now += ServiceSupervisor.PAGE_QUIET_MS;
		step = step(LiveDataPolicy.SERVICE_FREEZEFRAME, true, true, true, true, false);
		assertTrue("ten seconds without a new value: the live data comes back",
			step.startLiveData);
		assertFalse("and the trip is not held paused for ever", step.pause);
	}

	@Test
	public void aUserScreenStaysWhileATripJustStarted()
	{
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_VEH_INFO, true, true, true, true, true);
		assertTrue(step.pause);
		assertFalse(step.startLiveData);
	}

	@Test
	public void aUserScreenGoesBackToLiveDataAfterTheLimitDuringATrip()
	{
		step(LiveDataPolicy.SERVICE_VEH_INFO, true, true, true, true, true);
		now += LIMIT;
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_VEH_INFO, true, true, true, true, true);
		assertFalse(step.pause);
		assertTrue(step.startLiveData);
	}

	@Test
	public void testControlBehavesLikeTheOtherScreens()
	{
		step(LiveDataPolicy.SERVICE_CTRL_MODE, true, true, true, true, true);
		now += LIMIT;
		assertTrue(step(LiveDataPolicy.SERVICE_CTRL_MODE, true, true, true, true, true).startLiveData);
	}

	@Test
	public void serviceNoneIsNeverAPause()
	{
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_NONE, true, true, true, true, true);
		assertFalse(step.pause);
	}

	@Test
	public void aFinishedReadingDoesNotPauseAgainWhenLiveDataCannotStart()
	{
		// the codes are over but the adapter has not finished its setup: the
		// switch waits, and the trip is not paused a second time
		step(LiveDataPolicy.SERVICE_READ_CODES, false, false, false, true, true);
		now += 1000L;
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_READ_CODES, true, true, false, true, true);
		assertFalse(step.pause);
		assertFalse(step.startLiveData);

		now += 1000L;
		step = step(LiveDataPolicy.SERVICE_READ_CODES, true, true, false, true, true);
		assertFalse("the pause does not restart", step.pause);
		assertFalse(step.startLiveData);
	}

	@Test
	public void theAdapterSetupIsRememberedForTheConnection()
	{
		// the setup finished once, and the momentary status is gone afterwards
		step(LiveDataPolicy.SERVICE_DATA, true, true, true, true, true);
		now += 1000L;
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_NONE, true, true, false, true, true);
		assertTrue("live data still comes back", step.startLiveData);
	}

	@Test
	public void aNewConnectionForgetsTheAdapterSetup()
	{
		step(LiveDataPolicy.SERVICE_DATA, true, true, true, true, true);
		now += 1000L;
		supervisor.resetAdapter(now);
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_NONE, true, true, false, true, true);
		assertFalse(step.startLiveData);
	}

	@Test
	public void theStatusEventIsEnoughProofOfTheSetup()
	{
		// the tick never sees ECU_DETECTED, but the status event did
		supervisor.noteAdapterSetUp();
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_NONE, true, true, false, true, true);
		assertTrue(step.startLiveData);
	}

	@Test
	public void aLiveDataAnswerIsEnoughProofOfTheSetup()
	{
		// the screen started live data before the first tick and answers arrived
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_DATA, true, true,
			false, 1L, true, true, now);
		assertFalse(step.startLiveData);

		// the codes are read: the setup must still be known
		now += 1000L;
		step = supervisor.update(LiveDataPolicy.SERVICE_READ_CODES, true, true, false, 0L,
			true, true, now);
		assertTrue("live data comes back", step.startLiveData);
	}

	@Test
	public void theServiceLimitCanBeShortened()
	{
		supervisor.setServiceLimitMs(3000L);
		step(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true);
		now += 3000L;
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true);
		assertTrue("the demo does not wait a minute", step.startLiveData);
	}

	@Test
	public void aNewReadingStartsAgainAfterTheUserLeavesAndComesBack()
	{
		step(LiveDataPolicy.SERVICE_READ_CODES, true, true, true, true, true);
		now += 1000L;
		step(LiveDataPolicy.SERVICE_DATA, true, true, true, true, true);
		now += 1000L;
		ServiceSupervisor.Step step = step(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true);
		assertTrue("a new reading pauses the trip again", step.pause);
	}

	/**
	 * His K8 follow-up: a page which reads values gives the live data back as soon
	 * as it has read all of them once, and never later than ten seconds after the
	 * last new value. These are the cases he named.
	 */
	private ServiceSupervisor.Step page(int service)
	{
		return step(service, true, true, true, true, true);
	}

	@Test
	public void aPageWhichReadAllItsValuesGivesLiveDataBackAtOnce()
	{
		// the page opens first, then it reads its values: progress belongs to it
		page(LiveDataPolicy.SERVICE_FREEZEFRAME);
		supervisor.notePageProgress(true, now);
		ServiceSupervisor.Step step = page(LiveDataPolicy.SERVICE_FREEZEFRAME);
		assertTrue("live data comes back", step.startLiveData);
		assertFalse("and the trip is not paused", step.pause);
	}

	@Test
	public void aPageWhichKeepsSendingNewValuesStaysOpen()
	{
		assertFalse(page(LiveDataPolicy.SERVICE_VEH_INFO).startLiveData);
		now += 9000L;
		supervisor.notePageProgress(false, now);
		assertFalse("a new value moves the moment on", page(LiveDataPolicy.SERVICE_VEH_INFO)
			.startLiveData);
		now += 9000L;
		supervisor.notePageProgress(false, now);
		assertFalse("and again", page(LiveDataPolicy.SERVICE_VEH_INFO).startLiveData);
		now += 9000L;
		supervisor.notePageProgress(true, now);
		assertTrue("until every value has arrived once", page(LiveDataPolicy.SERVICE_VEH_INFO)
			.startLiveData);
	}

	@Test
	public void aPageWhichAnswersNothingGivesUpAfterTenSeconds()
	{
		assertFalse(page(LiveDataPolicy.SERVICE_FREEZEFRAME).startLiveData);
		now += ServiceSupervisor.PAGE_QUIET_MS - 1L;
		assertFalse("still within the ten seconds", page(LiveDataPolicy.SERVICE_FREEZEFRAME)
			.startLiveData);
		now += 1L;
		assertTrue("ten seconds after the page opened", page(LiveDataPolicy.SERVICE_FREEZEFRAME)
			.startLiveData);
	}

	@Test
	public void aPageWhichStopsSendingEndsTenSecondsAfterTheLastValue()
	{
		now += 2000L;
		supervisor.notePageProgress(false, now);
		page(LiveDataPolicy.SERVICE_FREEZEFRAME);
		now += ServiceSupervisor.PAGE_QUIET_MS - 1L;
		assertFalse(page(LiveDataPolicy.SERVICE_FREEZEFRAME).startLiveData);
		now += 1L;
		assertTrue("ten seconds after the last new value", page(LiveDataPolicy.SERVICE_FREEZEFRAME)
			.startLiveData);
	}

	@Test
	public void twoComputersKeepThePageOpen()
	{
		// the second computer answers eight seconds after the first one stopped
		page(LiveDataPolicy.SERVICE_VEH_INFO);
		now += 8000L;
		supervisor.notePageProgress(false, now);
		assertFalse(page(LiveDataPolicy.SERVICE_VEH_INFO).startLiveData);
		now += 8000L;
		supervisor.notePageProgress(false, now);
		assertFalse("the second computer is still being read",
			page(LiveDataPolicy.SERVICE_VEH_INFO).startLiveData);
	}

	@Test
	public void leavingThePageEarlyGivesLiveDataBackAtOnce()
	{
		page(LiveDataPolicy.SERVICE_VEH_INFO);
		ServiceSupervisor.Step back = step(LiveDataPolicy.SERVICE_NONE, true, true, true, true, true);
		assertTrue("the page is gone, so live data starts", back.startLiveData);
	}

	@Test
	public void theTestControlPageKeepsItsOwnRule()
	{
		// it is not a page which reads its values once: it keeps asking while it is
		// open, and only a running trip may take it away after the limit
		supervisor.notePageProgress(true, now);
		assertFalse(page(LiveDataPolicy.SERVICE_CTRL_MODE).startLiveData);
		now += LIMIT - 1L;
		assertFalse(page(LiveDataPolicy.SERVICE_CTRL_MODE).startLiveData);
		now += 1L;
		assertTrue("after the limit of another service",
			page(LiveDataPolicy.SERVICE_CTRL_MODE).startLiveData);
	}
}
