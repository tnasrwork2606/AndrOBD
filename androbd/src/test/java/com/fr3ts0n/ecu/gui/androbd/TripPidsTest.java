package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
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
		// 0x0B intake manifold pressure is picked, 0x0C rpm is not
		int[] merged = TripPids.merge(new int[]{0x0B});
		assertEquals(TripPids.REQUIRED.length + 1, merged.length);
		boolean kept = false;
		for (int pid : merged)
		{
			if (pid == 0x0B)
			{
				kept = true;
			}
		}
		assertTrue("the picked PID is kept", kept);
		for (int pid : TripPids.REQUIRED)
		{
			assertTrue(TripPids.isRequired(pid));
		}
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

	/** the rest of the list the car is asked for, one test per reading */
	@Test
	public void theFullListIsRequested()
	{
		// the lamp and the code count 01, load 04, fuel trim 06 and 07, timing 0E,
		// intake air 0F, O2 14 and 15, voltage 42, pedal 49 and 4A, commanded
		// throttle 4C
		int[] expected = {0x01, 0x04, 0x05, 0x06, 0x07, 0x0C, 0x0D, 0x0E, 0x0F, 0x10,
			0x11, 0x14, 0x15, 0x42, 0x45, 0x47, 0x49, 0x4A, 0x4C};
		assertArrayEquals(expected, TripPids.REQUIRED);
	}
}
