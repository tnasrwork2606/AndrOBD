package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * R3: the grey rule belongs to the live data only.
 * <p>
 * Freeze frame values are not in the live readings, so the rule for a live
 * reading greyed every one of them for ever, with no bar. The list is the same
 * list for every service, so the rule has to know which service is being shown.
 */
public class FreezeFrameColourTest
{
	private static final long NOW = 1_700_000_000_000L;

	@Test
	public void aFreezeFrameValueIsNeverGreyed()
	{
		// the freeze frame answer was just read, but it is not a live reading
		assertFalse(LiveDataPolicy.isReadingStale(LiveDataPolicy.SERVICE_FREEZEFRAME,
			false, -1L, 3000L, NOW));
		assertFalse("nor while the live data is stalled",
			LiveDataPolicy.isReadingStale(LiveDataPolicy.SERVICE_FREEZEFRAME, true, -1L, 3000L, NOW));
		assertFalse("the vehicle information is not live either",
			LiveDataPolicy.isReadingStale(LiveDataPolicy.SERVICE_VEH_INFO, false, -1L, 3000L, NOW));
	}

	@Test
	public void aLiveReadingIsStillGreyedWhenItIsOld()
	{
		assertTrue("no answer yet", LiveDataPolicy.isReadingStale(
			LiveDataPolicy.SERVICE_DATA, false, -1L, 3000L, NOW));
		assertTrue("an old answer", LiveDataPolicy.isReadingStale(
			LiveDataPolicy.SERVICE_DATA, false, NOW - 5000L, 3000L, NOW));
		assertFalse("a fresh answer", LiveDataPolicy.isReadingStale(
			LiveDataPolicy.SERVICE_DATA, false, NOW - 100L, 3000L, NOW));
	}

	/** the list itself cannot be built without a phone: its source is checked here */
	@Test
	public void theListAsksWhichServiceItIsShowing() throws java.io.IOException
	{
		java.io.File file = null;
		for (String candidate : new String[]{
			"androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/ObdItemAdapter.java",
			"src/main/java/com/fr3ts0n/ecu/gui/androbd/ObdItemAdapter.java",
			"../androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/ObdItemAdapter.java"})
		{
			if (new java.io.File(candidate).isFile())
			{
				file = new java.io.File(candidate);
				break;
			}
		}
		assertTrue("the source of the list was found", file != null);
		String source = new String(java.nio.file.Files.readAllBytes(file.toPath()),
			java.nio.charset.Charset.forName("UTF-8"));
		assertTrue("the grey rule is given the service which is being shown",
			source.contains("getService()"));
		assertFalse("and it is not the rule for live data alone",
			source.contains("isReadingStale(TripService.isLiveDataStalled()"));
	}
}
