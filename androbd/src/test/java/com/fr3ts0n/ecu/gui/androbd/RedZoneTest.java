package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The red zone is a setting, off by default, and never hard-coded to 6000.
 */
public class RedZoneTest
{
	@Test
	public void theRedZoneIsOffByDefault()
	{
		assertEquals(RedZone.OFF, RedZone.normalize(0));
		assertFalse(RedZone.isActive(0));
		assertEquals(0, RedZone.startRpm(0));
	}

	@Test
	public void aChosenStartIsKept()
	{
		assertEquals(4000, RedZone.normalize(4000));
		assertEquals(6000, RedZone.normalize(6000));
		assertEquals(7000, RedZone.normalize(7000));
		assertTrue(RedZone.isActive(6000));
		assertEquals(6000, RedZone.startRpm(6000));
	}

	@Test
	public void anythingOutsideTheChoicesMeansOff()
	{
		assertEquals(RedZone.OFF, RedZone.normalize(3000));
		assertEquals(RedZone.OFF, RedZone.normalize(8000));
		assertEquals(RedZone.OFF, RedZone.normalize(-100));
	}

	@Test
	public void theSettingRoundsToTheThousandTheDialShows()
	{
		assertEquals(7000, RedZone.normalize(6500));
		assertEquals(4000, RedZone.normalize(4400));
	}

	@Test
	public void aReadingInsideTheZoneIsReported()
	{
		assertTrue(RedZone.isInside(6000, 6100.0));
		assertTrue(RedZone.isInside(6000, 6000.0));
		assertFalse(RedZone.isInside(6000, 5999.0));
	}

	@Test
	public void withNoZoneNothingIsInsideIt()
	{
		assertFalse(RedZone.isInside(RedZone.OFF, 7000.0));
	}

	@Test
	public void aMissingReadingIsNotInsideTheZone()
	{
		assertFalse(RedZone.isInside(6000, Double.NaN));
	}

	@Test
	public void theChoicesRunFromFourToSevenThousand()
	{
		assertEquals(4000, RedZone.MIN_RPM);
		assertEquals(7000, RedZone.MAX_RPM);
	}
}
