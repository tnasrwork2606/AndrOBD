package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * A short trip must not read "0 min", and the totals which were never measured
 * must not read zero.
 */
public class TripFormatTest
{
	@Test
	public void aTripUnderAMinuteIsShownInSeconds()
	{
		assertEquals("5 s", TripFormat.duration(5000L));
		assertEquals("45 s", TripFormat.duration(45000L));
		assertEquals("59 s", TripFormat.duration(59999L));
	}

	@Test
	public void aWholeMinuteIsShownInMinutes()
	{
		assertEquals("1 min", TripFormat.duration(60000L));
		assertEquals("9 min", TripFormat.duration(9L * 60000L));
		assertEquals("59 min", TripFormat.duration(59L * 60000L));
	}

	@Test
	public void anHourAndMoreIsShownAsHoursAndMinutes()
	{
		assertEquals("1:00", TripFormat.duration(60L * 60000L));
		assertEquals("2:05", TripFormat.duration(125L * 60000L));
	}

	@Test
	public void aTotalWhichWasNeverMeasuredIsZeroLength()
	{
		assertEquals("0 s", TripFormat.duration(0L));
		assertEquals("0 s", TripFormat.duration(-500L));
	}
}
