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
	public void noAnswersShowsZero()
	{
		assertEquals("0.0 answers a second", StallLog.rateLine(0.0));
		assertTrue("nothing else is added", StallLog.rateLine(0.0).indexOf('\n') < 0);
	}
}
