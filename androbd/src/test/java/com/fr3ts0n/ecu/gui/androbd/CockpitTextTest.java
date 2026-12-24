package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The cockpit writes Western digits in every language, and a missing value is
 * always the same two dashes.
 */
public class CockpitTextTest
{
	@Test
	public void aMissingValueIsTwoDashes()
	{
		assertEquals("--", CockpitText.MISSING);
		assertEquals("--", CockpitText.number(Double.NaN, 0));
		assertEquals("--", CockpitText.number(Double.NEGATIVE_INFINITY, 1));
		assertEquals("--", CockpitText.numberTrimmed(Double.NaN, 2));
	}

	@Test
	public void wholeNumbersHaveNoDecimalPart()
	{
		assertEquals("2200", CockpitText.number(2200.0, 0));
		assertEquals("83", CockpitText.number(82.6, 0));
		assertEquals("85", CockpitText.number(85.0, 0));
	}

	@Test
	public void decimalsAreRoundedNotCut()
	{
		assertEquals("83.5", CockpitText.number(83.456, 1));
		assertEquals("13.8", CockpitText.number(13.81, 1));
		assertEquals("0.9", CockpitText.number(0.94, 1));
	}

	@Test
	public void theDigitsAreWestern()
	{
		String text = CockpitText.number(1234567.0, 0);
		assertEquals("1234567", text);
		for (int i = 0; i < text.length(); i++)
		{
			char digit = text.charAt(i);
			assertTrue("western digit at " + i, digit >= '0' && digit <= '9');
		}
	}

	@Test
	public void theDecimalPointIsAPoint()
	{
		assertTrue(CockpitText.number(8.3, 1).indexOf('.') > 0);
		assertFalse(CockpitText.number(8.3, 1).contains(","));
	}

	@Test
	public void trailingZerosAreDroppedWhenAsked()
	{
		assertEquals("8.3", CockpitText.numberTrimmed(8.30, 2));
		assertEquals("8", CockpitText.numberTrimmed(8.0, 2));
		assertEquals("8.25", CockpitText.numberTrimmed(8.25, 2));
	}
}
