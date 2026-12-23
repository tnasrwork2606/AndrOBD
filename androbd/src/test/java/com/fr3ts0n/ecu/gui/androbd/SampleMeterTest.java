package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * The measured request rate drives the slow mode switch, so it has to be
 * counted from arrival times and not estimated.
 */
public class SampleMeterTest
{
	@Test
	public void countsAnswersPerSecond()
	{
		SampleMeter meter = new SampleMeter(10000L);
		for (int i = 0; i < 40; i++)
		{
			meter.add(1000L + i * 250L); // 4 per second for ten seconds
		}
		assertEquals(4.0, meter.perSecond(1000L + 39 * 250L), 0.2);
	}

	@Test
	public void emptyMeterIsZero()
	{
		assertEquals(0.0, new SampleMeter().perSecond(1000L), 0.0001);
	}

	@Test
	public void oldAnswersLeaveTheWindow()
	{
		SampleMeter meter = new SampleMeter(10000L);
		meter.add(0L);
		meter.add(1000L);
		assertEquals(2.0, meter.perSecond(1000L), 0.2);
		// both answers are older than the window, so the measured rate is zero
		assertEquals(0.0, meter.perSecond(20000L), 0.0001);
		// one fresh answer measures one per second
		meter.add(20000L);
		assertEquals(1.0, meter.perSecond(20000L), 0.2);
	}

	@Test
	public void totalCountsEverything()
	{
		SampleMeter meter = new SampleMeter();
		meter.add(1L);
		meter.add(2L);
		assertEquals(2L, meter.totalCount());
		meter.reset();
		assertEquals(0L, meter.totalCount());
	}
}
