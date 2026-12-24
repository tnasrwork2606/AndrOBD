package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * A tape puts a value by its distance from the middle, and the numbers beside it
 * stay on whole steps.
 */
public class TapeScaleTest
{
	private static final double TOLERANCE = 0.001;

	private final TapeScale speed = new TapeScale(10.0, 40.0);

	@Test
	public void aHigherValueSitsAboveTheMiddle()
	{
		assertEquals(40.0, speed.offsetFor(70.0, 60.0), TOLERANCE);
	}

	@Test
	public void aLowerValueSitsBelowTheMiddle()
	{
		assertEquals(-40.0, speed.offsetFor(50.0, 60.0), TOLERANCE);
	}

	@Test
	public void theMiddleValueIsInTheMiddle()
	{
		assertEquals(0.0, speed.offsetFor(60.0, 60.0), TOLERANCE);
	}

	@Test
	public void oneStepIsOneLabelApart()
	{
		assertEquals(40.0, speed.offsetFor(80.0, 70.0), TOLERANCE);
		assertEquals(80.0, speed.offsetFor(90.0, 70.0), TOLERANCE);
	}

	@Test
	public void theFirstLabelIsOnAWholeStep()
	{
		assertEquals(60.0, speed.firstLabelAtOrAbove(55.0), TOLERANCE);
		assertEquals(60.0, speed.firstLabelAtOrAbove(60.0), TOLERANCE);
		assertEquals(50.0, speed.firstLabelAtOrAbove(41.0), TOLERANCE);
	}

	@Test
	public void theLabelsThatFitAboveAndBelowAreCounted()
	{
		assertEquals(5, speed.labelsInHalf(200f));
		assertEquals(1, speed.labelsInHalf(40f));
	}

	@Test
	public void aRevTapeCountsInFiveHundreds()
	{
		TapeScale revs = new TapeScale(500.0, 30.0);
		assertEquals(30.0, revs.offsetFor(2500.0, 2000.0), TOLERANCE);
		assertEquals(2000.0, revs.firstLabelAtOrAbove(1750.0), TOLERANCE);
	}

	@Test
	public void aMissingValueDoesNotThrowTheTapeOff()
	{
		assertEquals(0.0, speed.offsetFor(Double.NaN, 60.0), TOLERANCE);
		assertEquals(0.0, speed.offsetFor(60.0, Double.NaN), TOLERANCE);
	}

	@Test
	public void theStepAndItsPixelsAreKept()
	{
		assertEquals(10.0, speed.getStep(), TOLERANCE);
		assertEquals(40.0, speed.stepPixels(), TOLERANCE);
	}
}
