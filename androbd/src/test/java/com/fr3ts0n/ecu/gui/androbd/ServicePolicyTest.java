package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The service must not stay connected forever with nothing to record.
 */
public class ServicePolicyTest
{
	@Test
	public void stopsWhenNoTripStartsInTime()
	{
		assertFalse(ServicePolicy.shouldStop(true, false, 1000L, 1000L + ServicePolicy.NO_TRIP_TIMEOUT_MS - 1L));
		assertTrue(ServicePolicy.shouldStop(true, false, 1000L, 1000L + ServicePolicy.NO_TRIP_TIMEOUT_MS));
	}

	@Test
	public void neverStopsWhileRecording()
	{
		assertFalse(ServicePolicy.shouldStop(true, true, 1000L, 1000L + ServicePolicy.NO_TRIP_TIMEOUT_MS * 3L));
	}

	@Test
	public void doesNothingWhenNotConnected()
	{
		assertFalse(ServicePolicy.shouldStop(false, false, -1L, 100000L));
	}

	@Test
	public void aFailureWithNoTripLeavesNothingToDo()
	{
		assertTrue(ServicePolicy.shouldStopAfterFailure(false, false));
		assertFalse(ServicePolicy.shouldStopAfterFailure(true, false));
		assertFalse(ServicePolicy.shouldStopAfterFailure(false, true));
	}
}
