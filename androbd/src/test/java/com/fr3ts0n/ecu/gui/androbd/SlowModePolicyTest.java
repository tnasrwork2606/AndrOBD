package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * Slow mode enters below nine answers per second and leaves above twelve, so a
 * rate around the limit cannot flip it every second.
 */
public class SlowModePolicyTest
{
	private SlowModePolicy policy;

	@Before
	public void setUp()
	{
		policy = new SlowModePolicy();
	}

	@Test
	public void entersSlowModeBelowNine()
	{
		assertTrue(policy.update(8.9));
		assertTrue(policy.isSlow());
	}

	@Test
	public void staysNormalBetweenNineAndTwelve()
	{
		assertFalse(policy.update(10.0));
		assertFalse(policy.update(11.9));
	}

	@Test
	public void leavesSlowModeOnlyAboveTwelve()
	{
		policy.update(5.0);
		assertTrue(policy.isSlow());
		assertTrue(policy.update(11.9));
		assertFalse(policy.update(12.1));
		assertFalse(policy.isSlow());
	}

	@Test
	public void aRateOnTheLimitDoesNotFlip()
	{
		policy.update(8.0);
		assertTrue(policy.isSlow());
		for (int i = 0; i < 10; i++)
		{
			assertTrue(policy.update(10.5));
		}
	}
}
