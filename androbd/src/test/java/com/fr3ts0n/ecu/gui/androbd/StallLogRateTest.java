package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * His K3: show the measured answers per second in the Stall log screen.
 * <p>
 * The number is what the adapter really delivered, so it is the same number the
 * measurement in CanRateTest reports, one decimal and in words a driver can read.
 */
public class StallLogRateTest
{
	@Test
	public void theRateIsShownWithOneDecimal()
	{
		assertEquals("3.9 answers a second", StallLog.rateLine(3.94));
	}

	@Test
	public void aFastLinkShowsItsRealNumber()
	{
		assertEquals("40.0 answers a second", StallLog.rateLine(40.0));
	}

	@Test
	public void theLineShowsTheRateTheRunningTripMeasured()
	{
		// the stall log opens its own store, so the rate has to come from the
		// recorder which measures it, not from a fresh store (which is always 0.0)
		TripRecorder.setMeasuredRate(8.9);
		assertEquals("8.9 answers a second", StallLog.rateLine(TripRecorder.measuredRate()));
		TripRecorder.setMeasuredRate(0.0);
		assertEquals("0.0 answers a second", StallLog.rateLine(TripRecorder.measuredRate()));
	}

	@Test
	public void theLastLineNamesTheCarAndTheMoment()
	{
		long at = 1_766_000_000_000L;
		String line = StallLog.lastLine(new String[]{"38.1", "BMW", String.valueOf(at)});
		assertTrue("starts with Last: " + line, line.startsWith("Last: 38.1 answers a second, BMW, "));
		assertTrue("and the moment: " + line, line.length() > "Last: 38.1 answers a second, BMW, ".length());
	}

	@Test
	public void noAnswersShowsZero()
	{
		assertEquals("0.0 answers a second", StallLog.rateLine(0.0));
		assertTrue("nothing else is added", StallLog.rateLine(0.0).indexOf('\n') < 0);
	}
}
