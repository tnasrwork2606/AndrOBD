package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The service numbers the live data decision tells apart.
 */
public class LiveDataPolicyTest
{
	@Test
	public void liveDataAndNothingAreNotReadingServices()
	{
		assertFalse(LiveDataPolicy.isReadingService(LiveDataPolicy.SERVICE_NONE));
		assertFalse(LiveDataPolicy.isReadingService(LiveDataPolicy.SERVICE_DATA));
	}

	@Test
	public void everyOtherServiceIsAReadingService()
	{
		assertTrue(LiveDataPolicy.isReadingService(LiveDataPolicy.SERVICE_FREEZEFRAME));
		assertTrue(LiveDataPolicy.isReadingService(LiveDataPolicy.SERVICE_READ_CODES));
		assertTrue(LiveDataPolicy.isReadingService(LiveDataPolicy.SERVICE_PENDINGCODES));
		assertTrue(LiveDataPolicy.isReadingService(LiveDataPolicy.SERVICE_PERMACODES));
		assertTrue(LiveDataPolicy.isReadingService(LiveDataPolicy.SERVICE_VEH_INFO));
		assertTrue(LiveDataPolicy.isReadingService(LiveDataPolicy.SERVICE_CTRL_MODE));
	}

	@Test
	public void theCodeServicesAreTheOnesWhichUseTheQueue()
	{
		assertTrue(LiveDataPolicy.isCodesService(LiveDataPolicy.SERVICE_READ_CODES));
		assertTrue(LiveDataPolicy.isCodesService(LiveDataPolicy.SERVICE_PENDINGCODES));
		assertTrue(LiveDataPolicy.isCodesService(LiveDataPolicy.SERVICE_PERMACODES));
		assertTrue(LiveDataPolicy.isCodesService(LiveDataPolicy.SERVICE_CLEAR_CODES));
		assertFalse(LiveDataPolicy.isCodesService(LiveDataPolicy.SERVICE_FREEZEFRAME));
		assertFalse(LiveDataPolicy.isCodesService(LiveDataPolicy.SERVICE_VEH_INFO));
		assertFalse(LiveDataPolicy.isCodesService(LiveDataPolicy.SERVICE_CTRL_MODE));
	}

	@Test
	public void theScreensWhichNeverFillTheQueueAreTheUserScreens()
	{
		assertTrue(LiveDataPolicy.isUserScreenService(LiveDataPolicy.SERVICE_FREEZEFRAME));
		assertTrue(LiveDataPolicy.isUserScreenService(LiveDataPolicy.SERVICE_VEH_INFO));
		assertTrue(LiveDataPolicy.isUserScreenService(LiveDataPolicy.SERVICE_CTRL_MODE));
		assertFalse(LiveDataPolicy.isUserScreenService(LiveDataPolicy.SERVICE_READ_CODES));
	}

	/** the OBD data list greys a reading which is no longer live */
	@Test
	public void aReadingIsStaleWhenItIsOldOrNothingIsLive()
	{
		long now = 1_000_000L;
		assertTrue("a stalled link makes every reading stale",
			LiveDataPolicy.isReadingStale(true, now - 100L, 3000L, now));
		assertTrue("a reading which never came is stale",
			LiveDataPolicy.isReadingStale(false, -1L, 3000L, now));
		assertTrue("an answer older than its own limit is stale",
			LiveDataPolicy.isReadingStale(false, now - 3001L, 3000L, now));
		assertFalse("a fresh answer is live",
			LiveDataPolicy.isReadingStale(false, now - 200L, 3000L, now));
		assertFalse("and one exactly at its limit is still live",
			LiveDataPolicy.isReadingStale(false, now - 3000L, 3000L, now));
	}
}
