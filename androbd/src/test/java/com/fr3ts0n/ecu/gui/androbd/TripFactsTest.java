package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;

import org.junit.Test;

/**
 * Items 7 and 8 of his review: the protocol of a trip was stored as ">" because
 * the prompt of the adapter was taken for the answer to ATDP, and a trip could
 * show 0.0 answers per second because the rate of its last ten seconds was kept
 * instead of the average of the whole trip.
 */
public class TripFactsTest
{
	private static final long HOUR = 3600000L;

	@Test
	public void thePromptIsNotAProtocolName()
	{
		assertTrue("the prompt alone is not an answer", ElmProt.isOnlyPrompt(">"));
		assertTrue(ElmProt.isOnlyPrompt(" > \r"));
		assertTrue(ElmProt.isOnlyPrompt(">>"));
		assertTrue("empty text says nothing", ElmProt.isOnlyPrompt(""));
		assertTrue(ElmProt.isOnlyPrompt(null));
		assertFalse("a real answer is a protocol name",
			ElmProt.isOnlyPrompt("AUTO, ISO 15765-4 (CAN 11/500)"));
		assertFalse(ElmProt.isOnlyPrompt("ELM327 v1.5"));
	}

	@Test
	public void anOldTripNeverShowsThePrompt()
	{
		assertNull("a trip which stored the prompt shows nothing", TripStore.cleanProtocol(">"));
		assertNull(TripStore.cleanProtocol(" >\n"));
		assertNull(TripStore.cleanProtocol(""));
		assertNull(TripStore.cleanProtocol(null));
		assertEquals("a real protocol is shown as it was stored",
			"AUTO, ISO 15765-4 (CAN 11/500)",
			TripStore.cleanProtocol("AUTO, ISO 15765-4 (CAN 11/500)"));
		assertEquals("ELM327 v1.5", TripStore.cleanProtocol(" ELM327 v1.5 "));
	}

	@Test
	public void theRateIsTheAverageOfTheWholeTrip()
	{
		// a trip of one hour with 14760 answers is 4.1 answers a second, even
		// when its last ten seconds were quiet
		assertEquals(4.1, TripStore.averageRate(14760L, HOUR, 0.0), 0.0001);
		assertEquals("a fast link", 39.0, TripStore.averageRate(140400L, HOUR, 0.0), 0.0001);
		assertEquals("nothing to divide keeps what the recorder measured",
			6.5, TripStore.averageRate(0L, HOUR, 6.5), 0.0001);
		assertEquals("a trip which just started does not divide by zero",
			2.0, TripStore.averageRate(100L, 0L, 2.0), 0.0001);
		assertTrue("a real trip never shows 0.0",
			TripStore.averageRate(1L, HOUR, 0.0) > 0.0);
	}

	@Test
	public void aMomentAfterTheLastReadingStillBelongsToItsTrip()
	{
		long end = 1_700_000_000_000L;
		// the engine stopped and he tapped the button ten seconds later
		assertEquals("the moment after the end is kept", end + TripLogic.END_GRACE_MS,
			TripStore.marksLimit(end, Long.MAX_VALUE));
		assertTrue("and it is past the last reading",
			TripStore.marksLimit(end, Long.MAX_VALUE) >= end + 10000L);
		// the next trip started a minute later: nothing of it comes in
		long nextStart = end + 60000L;
		assertEquals("the next trip's moments are not this trip's",
			nextStart, TripStore.marksLimit(end, nextStart));
	}
}
