package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * A needle angle follows the dial: the minimum rests at the start, the maximum
 * sits at the end of the sweep, and anything outside the dial stops at the edge.
 */
public class GaugeScaleTest
{
	private static final float TOLERANCE = 0.001f;

	private final GaugeScale speed = new GaugeScale(0.0, 220.0);

	@Test
	public void theMinimumRestsAtTheStartOfTheSweep()
	{
		assertEquals(GaugeScale.START_DEGREES, speed.angleFor(0.0), TOLERANCE);
	}

	@Test
	public void theMaximumSitsAtTheEndOfTheSweep()
	{
		assertEquals(GaugeScale.START_DEGREES + GaugeScale.SWEEP_DEGREES, speed.angleFor(220.0),
			TOLERANCE);
	}

	@Test
	public void theMiddleOfTheDialIsHalfWayThroughTheSweep()
	{
		assertEquals(GaugeScale.START_DEGREES + GaugeScale.SWEEP_DEGREES / 2f, speed.angleFor(110.0),
			TOLERANCE);
	}

	@Test
	public void theSweepIsTwoHundredAndSeventyDegrees()
	{
		assertEquals(270f, GaugeScale.SWEEP_DEGREES, TOLERANCE);
		assertEquals(135f, GaugeScale.START_DEGREES, TOLERANCE);
	}

	@Test
	public void aValueBelowTheDialStopsAtTheStart()
	{
		assertEquals(GaugeScale.START_DEGREES, speed.angleFor(-40.0), TOLERANCE);
		assertTrue(speed.isOutOfRange(-40.0));
	}

	@Test
	public void aValueAboveTheDialStopsAtTheEnd()
	{
		assertEquals(GaugeScale.START_DEGREES + GaugeScale.SWEEP_DEGREES, speed.angleFor(400.0),
			TOLERANCE);
		assertTrue(speed.isOutOfRange(400.0));
	}

	@Test
	public void aMissingValueRestsTheNeedle()
	{
		assertEquals(GaugeScale.START_DEGREES, speed.angleFor(Double.NaN), TOLERANCE);
		assertTrue(speed.isOutOfRange(Double.NaN));
	}

	@Test
	public void aValueInsideTheDialIsNotOutOfRange()
	{
		assertFalse(speed.isOutOfRange(0.0));
		assertFalse(speed.isOutOfRange(219.9));
		assertFalse(speed.isOutOfRange(220.0));
	}

	@Test
	public void anAngleTurnsBackIntoItsValue()
	{
		assertEquals(0.0, speed.valueFor(GaugeScale.START_DEGREES), 0.001);
		assertEquals(110.0, speed.valueFor(GaugeScale.START_DEGREES + 135f), 0.001);
		assertEquals(220.0, speed.valueFor(GaugeScale.START_DEGREES + 270f), 0.001);
	}

	@Test
	public void theRevDialCountsInThousands()
	{
		GaugeScale revs = new GaugeScale(0.0, CockpitCarView.RPM_MAX_THOUSAND);
		assertEquals(GaugeScale.START_DEGREES + GaugeScale.SWEEP_DEGREES, revs.angleFor(7.0),
			TOLERANCE);
		assertEquals(GaugeScale.START_DEGREES + GaugeScale.SWEEP_DEGREES / 2f, revs.angleFor(3.5),
			TOLERANCE);
	}
}
