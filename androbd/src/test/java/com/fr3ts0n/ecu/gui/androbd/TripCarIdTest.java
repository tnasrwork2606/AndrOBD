/*
 * Yaris Monitor - which car a new trip is written under
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * His A after b14: his Honda trips were saved under the BMW, without a question, because a
 * trip with no recognised car fell back to the car which had been chosen last.
 * <p>
 * The rule now is one line and it is checked here: the trip belongs to the car the
 * fingerprint recognised, and to no car while it recognised none. The chosen car is never
 * a fallback, so the trip says "Car not known yet" until he answers.
 */
public class TripCarIdTest
{
	private static final long BMW = 2L;
	private static final long HONDA = 3L;

	@Test
	public void aRecognisedCarIsTheCarOfTheTrip()
	{
		assertEquals("the Honda", HONDA, TripService.tripCarId(HONDA));
		assertEquals("the BMW", BMW, TripService.tripCarId(BMW));
	}

	@Test
	public void noRecognisedCarMeansNoCarAndNotTheChosenOne()
	{
		assertEquals("no car at all", 0L, TripService.tripCarId(0L));
		assertEquals("and the store says so in words", "Car not known yet",
			TripStore.CAR_NOT_KNOWN);
	}
}
