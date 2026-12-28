package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/**
 * Which car is this: one match is taken, none or two are asked about.
 */
public class CarChoiceTest
{
	@Test
	public void oneMatchIsTakenWithoutAsking()
	{
		CarChoice choice = CarChoice.of(Collections.singletonList(Long.valueOf(2)));
		assertEquals(CarChoice.CHOSEN, choice.kind);
		assertEquals(2L, choice.carId);
		assertFalse(choice.asks());
	}

	@Test
	public void anUnknownCarIsAskedAbout()
	{
		CarChoice choice = CarChoice.of(Collections.<Long>emptyList());
		assertEquals(CarChoice.ASK_UNKNOWN, choice.kind);
		assertTrue(choice.asks());
	}

	@Test
	public void twoMatchingCarsAreAskedAboutNotGuessed()
	{
		CarChoice choice = CarChoice.of(Arrays.asList(Long.valueOf(1), Long.valueOf(3)));
		assertEquals(CarChoice.ASK_AMBIGUOUS, choice.kind);
		assertTrue(choice.asks());
	}

	@Test
	public void aNullAnswerIsAnUnknownCar()
	{
		assertEquals(CarChoice.ASK_UNKNOWN, CarChoice.of(null).kind);
	}

	@Test
	public void thePagesFollowTheChosenCarOnlyWhenItIsAnotherCar()
	{
		assertTrue(CarChoice.switchesPages(true, 2L, 1L));
		assertFalse(CarChoice.switchesPages(true, 1L, 1L));
		assertFalse(CarChoice.switchesPages(false, 2L, 1L));
	}
}
