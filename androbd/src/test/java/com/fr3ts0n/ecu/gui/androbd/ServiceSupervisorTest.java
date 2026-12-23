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

	private ServiceSupervisor.Step idle(boolean ready)
	{
		// service none, nothing queued, nothing pending, connected
		return supervisor.update(LiveDataPolicy.SERVICE_NONE, true, true, ready, true, false, now);
	}

	@Test
	public void liveDataStartsWhenTheAdapterIsReady()
	{
		ServiceSupervisor.Step step = idle(true);
		assertTrue(step.startLiveData);
		assertFalse(step.pause);
	}

	@Test
	public void liveDataIsNotAskedForBeforeTheAdapterIsReady()
	{
		// after a reconnect the service is none while the adapter sets itself up
		ServiceSupervisor.Step step = idle(false);
		assertFalse(step.startLiveData);
		assertFalse(step.pause);
	}

	@Test
	public void liveDataIsNotAskedForTwice()
	{
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_DATA,
			true, true, true, true, true, now);
		assertFalse(step.startLiveData);
		assertFalse(step.pause);
	}

	@Test
	public void nothingIsAskedForWithoutAConnection()
	{
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_NONE,
			true, true, true, false, false, now);
		assertFalse(step.startLiveData);
	}

	@Test
	public void faultCodesPauseTheTripWhileTheyAreRead()
	{
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_READ_CODES,
			false, false, true, true, true, now);
		assertTrue(step.pause);
		assertFalse(step.startLiveData);
	}

	@Test
	public void anEmptyQueueIsNotTheEndWhileTheLastAnswerIsMissing()
	{
		supervisor.update(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true, now);
		// the last command is sent, the answer has not arrived yet
		now += 1000L;
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_READ_CODES,
			true, false, true, true, true, now);
		assertTrue(step.pause);
		assertFalse(step.startLiveData);
	}

	@Test
	public void theCodesAreOverWhenTheLastAnswerArrived()
	{
		supervisor.update(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true, now);
		now += 1000L;
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_READ_CODES,
			true, true, true, true, true, now);
		assertFalse(step.pause);
		assertTrue(step.startLiveData);
	}

	@Test
	public void aStuckCodeReadIsOverAfterTheLimit()
	{
		supervisor.update(LiveDataPolicy.SERVICE_READ_CODES, false, false, true, true, true, now);
		now += LIMIT;
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_READ_CODES,
			false, false, true, true, true, now);
		assertFalse(step.pause);
		assertTrue(step.startLiveData);
	}

	@Test
	public void aUserScreenIsNeverTakenAwayWithoutATrip()
	{
		// freeze frame never fills the queue: an empty queue means nothing there
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_FREEZEFRAME,
			true, true, true, true, false, now);
		assertTrue(step.pause);
		assertFalse(step.startLiveData);

		now += LIMIT * 10L;
		step = supervisor.update(LiveDataPolicy.SERVICE_FREEZEFRAME, true, true, true, true,
			false, now);
		assertFalse("the screen stays", step.startLiveData);
		assertFalse("and the trip is not held paused for ever", step.pause);
	}

	@Test
	public void aUserScreenStaysWhileATripJustStarted()
	{
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_VEH_INFO,
			true, true, true, true, true, now);
		assertTrue(step.pause);
		assertFalse(step.startLiveData);
	}

	@Test
	public void aUserScreenGoesBackToLiveDataAfterTheLimitDuringATrip()
	{
		supervisor.update(LiveDataPolicy.SERVICE_VEH_INFO, true, true, true, true, true, now);
		now += LIMIT;
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_VEH_INFO,
			true, true, true, true, true, now);
		assertFalse(step.pause);
		assertTrue(step.startLiveData);
	}

	@Test
	public void testControlBehavesLikeTheOtherScreens()
	{
		supervisor.update(LiveDataPolicy.SERVICE_CTRL_MODE, true, true, true, true, true, now);
		now += LIMIT;
		assertTrue(supervisor.update(LiveDataPolicy.SERVICE_CTRL_MODE, true, true, true, true,
			true, now).startLiveData);
	}

	@Test
	public void serviceNoneIsNeverAPause()
	{
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_NONE,
			true, true, true, true, true, now);
		assertFalse(step.pause);
	}

	@Test
	public void aFinishedReadingDoesNotPauseAgainWhenLiveDataCannotStart()
	{
		// the codes are over but the adapter has not finished its setup: the
		// switch waits, and the trip is not paused a second time
		supervisor.update(LiveDataPolicy.SERVICE_READ_CODES, false, false, false, true, true, now);
		now += 1000L;
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_READ_CODES,
			true, true, false, true, true, now);
		assertFalse(step.pause);
		assertFalse(step.startLiveData);

		now += 1000L;
		step = supervisor.update(LiveDataPolicy.SERVICE_READ_CODES, true, true, false, true, true, now);
		assertFalse("the pause does not restart", step.pause);
		assertFalse(step.startLiveData);
	}

	@Test
	public void theAdapterSetupIsRememberedForTheConnection()
	{
		// the setup finished once, and the momentary status is gone afterwards
		supervisor.update(LiveDataPolicy.SERVICE_DATA, true, true, true, true, true, now);
		now += 1000L;
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_NONE, true, true,
			false, true, true, now);
		assertTrue("live data still comes back", step.startLiveData);
	}

	@Test
	public void aNewConnectionForgetsTheAdapterSetup()
	{
		supervisor.update(LiveDataPolicy.SERVICE_DATA, true, true, true, true, true, now);
		now += 1000L;
		supervisor.resetAdapter();
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_NONE, true, true,
			false, true, true, now);
		assertFalse(step.startLiveData);
	}

	@Test
	public void theReadingStartsAgainAfterTheUserLeavesAndComesBack()
	{
		supervisor.update(LiveDataPolicy.SERVICE_READ_CODES, true, true, true, true, true, now);
		// the user picks live data, then reads the codes again
		now += 1000L;
		supervisor.update(LiveDataPolicy.SERVICE_DATA, true, true, true, true, true, now);
		now += 1000L;
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_READ_CODES,
			false, false, true, true, true, now);
		assertTrue("a new reading pauses the trip again", step.pause);
	}
}
