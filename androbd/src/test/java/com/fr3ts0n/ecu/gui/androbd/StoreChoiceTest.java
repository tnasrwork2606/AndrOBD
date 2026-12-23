package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Demo data and real data are two databases. Every screen has to pick the one
 * that belongs to what is being recorded, and never mix them.
 */
public class StoreChoiceTest
{
	@Test
	public void aRunningDemoRecordingShowsTheDemoDatabase()
	{
		assertTrue(StoreChoice.useDemoStore(true, true, false));
		assertTrue(StoreChoice.useDemoStore(true, true, true));
	}

	@Test
	public void aRunningRealRecordingShowsTheRealDatabase()
	{
		// even when the medium is still set to demo: the recorder decides
		assertFalse(StoreChoice.useDemoStore(true, false, true));
		assertFalse(StoreChoice.useDemoStore(true, false, false));
	}

	@Test
	public void withNothingRunningTheSelectedMediumDecides()
	{
		assertTrue(StoreChoice.useDemoStore(false, false, true));
		assertFalse(StoreChoice.useDemoStore(false, false, false));
	}

	@Test
	public void aStaleDemoFlagDoesNotLeakIntoAStoppedRecorder()
	{
		// no service running: the runningDemo flag means nothing
		assertFalse(StoreChoice.useDemoStore(false, true, false));
	}
}
