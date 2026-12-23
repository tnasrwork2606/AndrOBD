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
	public void pressureBecomesKilopascal()
	{
		// intake manifold pressure, 14.5 psi is 100 kPa
		assertEquals(100.0, UnitNormalizer.toMetric(0x0B, 14.5, true), 0.1);
		assertEquals(UnitNormalizer.FAMILY_PRESSURE, UnitNormalizer.familyOf(0x0B));
		assertEquals(UnitNormalizer.FAMILY_PRESSURE, UnitNormalizer.familyOf(0x33));
	}

	@Test
	public void catalystTemperatureBecomesCelsius()
	{
		assertEquals(UnitNormalizer.FAMILY_TEMPERATURE, UnitNormalizer.familyOf(0x3C));
		assertEquals(UnitNormalizer.FAMILY_TEMPERATURE, UnitNormalizer.familyOf(0x3F));
		assertEquals(400.0, UnitNormalizer.toMetric(0x3C, 752.0, true), 0.001);
	}

	@Test
	public void storedReadingsCarryTheMetricUnitName()
	{
		assertEquals("km/h", UnitNormalizer.metricUnits(0x0D, "mph", true));
		assertEquals("km", UnitNormalizer.metricUnits(0x21, "miles", true));
		assertEquals("\u00B0C", UnitNormalizer.metricUnits(0x3C, "\u00B0F", true));
		assertEquals("g/s", UnitNormalizer.metricUnits(0x10, "lb/min", true));
		assertEquals("kPa", UnitNormalizer.metricUnits(0x0B, "psi", true));
		// a percentage keeps its name, and metric display keeps everything
		assertEquals("%", UnitNormalizer.metricUnits(0x11, "%", true));
		assertEquals("mph", UnitNormalizer.metricUnits(0x0D, "mph", false));
	}

	@Test
	public void otherReadingsAreUntouched()
	{
		assertEquals(1751.0, UnitNormalizer.toMetric(0x0C, 1751.0, true), 0.0001);
		assertEquals(24.7, UnitNormalizer.toMetric(0x11, 24.7, true), 0.0001);
		assertEquals(13.789, UnitNormalizer.toMetric(0x42, 13.789, true), 0.0001);
	}
}
