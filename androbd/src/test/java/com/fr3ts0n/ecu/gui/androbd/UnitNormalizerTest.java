package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Readings are stored metric whatever the display setting says.
 */
public class UnitNormalizerTest
{
	@Test
	public void metricValuesAreLeftAlone()
	{
		assertEquals(64.0, UnitNormalizer.toMetric(0x0D, 64.0, false), 0.0001);
		assertEquals(85.0, UnitNormalizer.toMetric(0x05, 85.0, false), 0.0001);
		assertEquals(5.5, UnitNormalizer.toMetric(0x10, 5.5, false), 0.0001);
	}

	@Test
	public void milesPerHourBecomeKilometresPerHour()
	{
		assertEquals(100.0, UnitNormalizer.toMetric(0x0D, 62.1371, true), 0.001);
	}

	@Test
	public void fahrenheitBecomesCelsius()
	{
		assertEquals(85.0, UnitNormalizer.toMetric(0x05, 185.0, true), 0.0001);
		assertEquals(20.0, UnitNormalizer.toMetric(0x0F, 68.0, true), 0.0001);
	}

	@Test
	public void poundsPerMinuteBecomeGramsPerSecond()
	{
		assertEquals(5.5, UnitNormalizer.toMetric(0x10, 0.7275, true), 0.01);
	}

	@Test
	public void milesBecomeKilometres()
	{
		assertEquals(16.09344, UnitNormalizer.toMetric(0x21, 10.0, true), 0.0001);
	}

	@Test
	public void otherReadingsAreUntouched()
	{
		assertEquals(1751.0, UnitNormalizer.toMetric(0x0C, 1751.0, true), 0.0001);
		assertEquals(24.7, UnitNormalizer.toMetric(0x11, 24.7, true), 0.0001);
		assertEquals(13.789, UnitNormalizer.toMetric(0x42, 13.789, true), 0.0001);
	}
}
