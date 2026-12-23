package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The recorder asks the adapter for live data itself, so a trip records with no
 * screen open, and it comes back after another service has finished.
 */
public class LiveDataPolicyTest
{
	@Test
	public void liveDataStartsOnceTheEcuIsDetected()
	{
		assertTrue(LiveDataPolicy.shouldStartLiveData(true, true, LiveDataPolicy.SERVICE_NONE));
	}

	@Test
	public void liveDataWaitsForTheEcu()
	{
		assertFalse(LiveDataPolicy.shouldStartLiveData(true, false, LiveDataPolicy.SERVICE_NONE));
	}

	@Test
	public void liveDataWaitsForTheConnection()
	{
		assertFalse(LiveDataPolicy.shouldStartLiveData(false, true, LiveDataPolicy.SERVICE_NONE));
	}

	@Test
	public void liveDataIsNotRestartedWhileItRuns()
	{
		assertFalse(LiveDataPolicy.shouldStartLiveData(true, true, LiveDataPolicy.SERVICE_DATA));
	}

	@Test
	public void liveDataIsNotStartedWhileFaultCodesAreBeingRead()
	{
		assertFalse(LiveDataPolicy.shouldStartLiveData(true, true, 0x03));
		assertFalse(LiveDataPolicy.shouldReturnToLiveData(true, true, 0x03));
	}

	@Test
	public void liveDataComesBackAfterFaultCodes()
	{
		assertTrue(LiveDataPolicy.shouldReturnToLiveData(true, true, LiveDataPolicy.SERVICE_NONE));
	}

	@Test
	public void liveDataDoesNotComeBackWithoutATrip()
	{
		assertFalse(LiveDataPolicy.shouldReturnToLiveData(true, false, LiveDataPolicy.SERVICE_NONE));
	}

	@Test
	public void anotherServiceIsAPause()
	{
		assertTrue(LiveDataPolicy.isPausedByAnotherService(0x03));
		assertTrue(LiveDataPolicy.isPausedByAnotherService(LiveDataPolicy.SERVICE_NONE));
		assertFalse(LiveDataPolicy.isPausedByAnotherService(LiveDataPolicy.SERVICE_DATA));
	}

	@Test
	public void anotherServiceStopsBeingBusyWhenItsQueueIsEmpty()
	{
		assertFalse(LiveDataPolicy.isOtherServiceFinished(0x03, true, 1000L, 2000L));
		assertTrue(LiveDataPolicy.isOtherServiceFinished(0x03, false, 1000L, 2000L));
	}

	@Test
	public void aStuckServiceIsOverAfterTheLimit()
	{
		long start = 1000L;
		assertFalse(LiveDataPolicy.isOtherServiceFinished(0x03, true, start,
			start + LiveDataPolicy.OTHER_SERVICE_LIMIT_MS - 1L));
		assertTrue(LiveDataPolicy.isOtherServiceFinished(0x03, true, start,
			start + LiveDataPolicy.OTHER_SERVICE_LIMIT_MS));
	}

	@Test
	public void liveDataAndNoServiceAreNeverAFinishedService()
	{
		assertFalse(LiveDataPolicy.isOtherServiceFinished(LiveDataPolicy.SERVICE_DATA, false,
			1000L, 999999L));
		assertFalse(LiveDataPolicy.isOtherServiceFinished(LiveDataPolicy.SERVICE_NONE, false,
			1000L, 999999L));
		assertFalse(LiveDataPolicy.isOtherServiceRunning(LiveDataPolicy.SERVICE_NONE));
		assertFalse(LiveDataPolicy.isOtherServiceRunning(LiveDataPolicy.SERVICE_DATA));
		assertTrue(LiveDataPolicy.isOtherServiceRunning(0x03));
	}
}
