package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * After the adapter is set up again, the live answers of the connection before it
 * are no proof of anything.
 * <p>
 * The supervisor kept saying that the setup was finished, because a live answer
 * had been seen once, so live data could start in the middle of the new setup:
 * the requests went into a protocol which was still initialising, and the setup
 * was cut short. The answer to the last adapter reset is the one that matters.
 */
public class AdapterResetTest
{
	private ServiceSupervisor supervisor;

	@Before
	public void setUp()
	{
		supervisor = new ServiceSupervisor();
	}

	/** a supervisor input with the live answer of the connection before the reset */
	private ServiceSupervisor.Step step(boolean adapterReady, long lastLiveAnswerMs, long now)
	{
		// nothing is reading, so the step says directly whether live data may start
		return supervisor.update(LiveDataPolicy.SERVICE_NONE, true, true, adapterReady,
			lastLiveAnswerMs, true, true, now);
	}

	@Test
	public void liveDataDoesNotStartDuringTheNewSetup()
	{
		// a connection which was reading, then the adapter is set up again
		step(true, 1000L, 1000L);
		assertTrue("the first connection is set up", supervisor.isAdapterSetUp());

		supervisor.resetAdapter(1500L);
		assertFalse("the reset forgets the setup", supervisor.isAdapterSetUp());

		// the live answers of the connection before the reset are still remembered
		ServiceSupervisor.Step duringSetup = step(false, 1000L, 2000L);
		assertFalse("the old live answer does not start live data again",
			duringSetup.startLiveData);
		assertFalse("and the setup does not count as finished", supervisor.isAdapterSetUp());
		assertFalse("the old live answer does not set the moment either",
			supervisor.adapterSetUpAtMs() > 0L);
	}

	@Test
	public void theNewSetupStartsLiveDataAgain()
	{
		step(true, 1000L, 1000L);
		supervisor.resetAdapter(1500L);
		step(false, 1000L, 2000L);
		// the new setup finishes and the ECU is found
		ServiceSupervisor.Step afterSetup = step(true, 0L, 3000L);
		assertTrue("the finished setup counts", supervisor.isAdapterSetUp());
		assertTrue("and live data starts", afterSetup.startLiveData);
		assertTrue("the moment is the new one", supervisor.adapterSetUpAtMs() == 3000L);
	}

	/** the status event of a finished setup clears what the reset was waiting for */
	@Test
	public void aFinishedSetupIsTheOneTheResetWaitedFor()
	{
		step(true, 1000L, 1000L);
		supervisor.resetAdapter(1500L);
		supervisor.noteAdapterSetUp();
		assertTrue("the event says the setup finished", supervisor.isAdapterSetUp());
		ServiceSupervisor.Step after = step(false, 1000L, 2000L);
		assertTrue("and live data may start", after.startLiveData);
	}
}
