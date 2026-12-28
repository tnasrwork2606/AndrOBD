package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

/**
 * The throttle sensor difference belongs to the Yaris: on another car its second
 * reading leaves the fast group, so it is not asked for continuously.
 */
public class ThrottleDifferenceCarTest
{
	@After
	public void backToTheYaris()
	{
		LiveValues.setCarId(CarProfile.YARIS);
	}

	@Test
	public void theYarisAsksForBothThrottleReadings()
	{
		LiveValues.setCarId(CarProfile.YARIS);
		assertTrue(CarProfile.hasThrottleSensorDifference(CarProfile.YARIS));
		assertTrue("the second throttle reading is fast on the Yaris", LiveValues.isFast(0x47));
		assertTrue(LiveValues.isFast(0x11));
	}

	@Test
	public void anotherCarDoesNotAskForTheSecondThrottleReading()
	{
		LiveValues.setCarId(3L);
		assertFalse(CarProfile.hasThrottleSensorDifference(3L));
		assertFalse("the second throttle reading is not fast on the Honda",
			LiveValues.isFast(0x47));
		// the first one stays fast: it is the throttle itself, on every car
		assertTrue(LiveValues.isFast(0x11));
		assertTrue(LiveValues.isFast(0x0C));
		assertTrue(LiveValues.isFast(0x0D));
	}

	@Test
	public void theCarIsRememberedWhereverItIsSet()
	{
		LiveValues.setCarId(2L);
		assertTrue(LiveValues.getCarId() == 2L);
		assertFalse(LiveValues.isFast(0x47));
		LiveValues.setCarId(CarProfile.YARIS);
		assertTrue(LiveValues.isFast(0x47));
	}
}
