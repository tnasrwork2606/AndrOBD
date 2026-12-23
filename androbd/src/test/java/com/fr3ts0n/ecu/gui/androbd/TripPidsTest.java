package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * A chart or dashboard selection must never take the trip readings away: without
 * RPM the trip rules stop seeing the engine and can close a running trip.
 */
public class TripPidsTest
{
	@Test
	public void aSelectionIsKeptAndTheTripPidsAreAdded()
	{
		// 0x0F intake air temperature is picked, 0x0C rpm is not
		assertArrayEquals(new int[]{0x05, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x45, 0x47},
			TripPids.merge(new int[]{0x0F}));
	}

	@Test
	public void nothingSelectedStillGivesTheTripPids()
	{
		assertArrayEquals(TripPids.REQUIRED, TripPids.merge(null));
		assertArrayEquals(TripPids.REQUIRED, TripPids.merge(new int[0]));
	}

	@Test
	public void aSelectionOfTripPidsOnlyChangesNothing()
	{
		assertArrayEquals(TripPids.REQUIRED, TripPids.merge(new int[]{0x0C, 0x0D}));
	}

	@Test
	public void theListHasNoDuplicates()
	{
		int[] merged = TripPids.merge(new int[]{0x0C, 0x0C, 0x05});
		assertArrayEquals(TripPids.REQUIRED, merged);
	}

	@Test
	public void theTripPidsAreTheOnesTheRecorderReads()
	{
		assertTrue(TripPids.isRequired(TripStore.PID_RPM));
		assertTrue(TripPids.isRequired(TripStore.PID_SPEED));
		assertTrue(TripPids.isRequired(TripStore.PID_MAF));
		assertTrue(TripPids.isRequired(TripStore.PID_TP));
		assertTrue(TripPids.isRequired(TripStore.PID_RELATIVE_TP));
		assertTrue(TripPids.isRequired(TripStore.PID_COOLANT));
	}
}
