package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * The adapter is retried while a trip is open, and never once it closed.
 */
public class ReconnectPolicyTest
{
	private ReconnectPolicy policy;

	@Before
	public void setUp()
	{
		policy = new ReconnectPolicy();
	}

	@Test
	public void retriesWhileTheTripIsOpen()
	{
		assertTrue(policy.shouldRetry(true, false, false, 1000L));
	}

	@Test
	public void doesNotRetryWhenConnected()
	{
		assertFalse(policy.shouldRetry(true, true, false, 1000L));
	}

	@Test
	public void doesNotRetryWhileAnAttemptIsRunning()
	{
		assertFalse(policy.shouldRetry(true, false, true, 1000L));
	}

	@Test
	public void doesNotRetryWhenNoTripIsOpen()
	{
		assertFalse(policy.shouldRetry(false, false, false, 1000L));
	}

	@Test
	public void keepsTheIntervalBetweenAttempts()
	{
		policy.onAttempt(1000L);
		assertFalse(policy.shouldRetry(true, false, false, 1000L + ReconnectPolicy.RETRY_INTERVAL_MS - 1L));
		assertTrue(policy.shouldRetry(true, false, false, 1000L + ReconnectPolicy.RETRY_INTERVAL_MS));
	}

	@Test
	public void givesUpAfterTheMaximumAttempts()
	{
		long now = 0L;
		for (int i = 0; i < ReconnectPolicy.MAX_ATTEMPTS; i++)
		{
			assertTrue(policy.shouldRetry(true, false, false, now));
			policy.onAttempt(now);
			now += ReconnectPolicy.RETRY_INTERVAL_MS;
		}
		assertFalse(policy.shouldRetry(true, false, false, now));
		assertEquals(ReconnectPolicy.MAX_ATTEMPTS, policy.getAttempts());
	}

	@Test
	public void aResetStartsOver()
	{
		policy.onAttempt(1000L);
		policy.reset();
		assertEquals(0, policy.getAttempts());
		assertTrue(policy.shouldRetry(true, false, false, 1000L));
	}
}
