package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * What a new fingerprint means for the running trip.
 * <p>
 * His review: a reset in the middle of a trip forgot the answer, so the app could
 * ask again in the same trip. Only a clearly different car ends the trip.
 */
public class CarChangeTest
{
	private static final long YARIS = 1L;
	private static final long BMW = 2L;

	@Test
	public void theSameCarKeepsTheTrip()
	{
		assertEquals("the same car", CarChange.KEEP, CarChange.of(YARIS, false, YARIS));
	}

	@Test
	public void aClearlyDifferentCarEndsTheTrip()
	{
		assertEquals("another car", CarChange.NEW_TRIP, CarChange.of(YARIS, false, BMW));
	}

	@Test
	public void noMatchOrSeveralIsNotAClearChange()
	{
		assertEquals("no match", CarChange.KEEP, CarChange.of(YARIS, true, 0L));
		assertEquals("no car id", CarChange.KEEP, CarChange.of(YARIS, false, 0L));
	}

	@Test
	public void aTripWithoutACarAsksOrTakesTheOneWhichMatched()
	{
		assertEquals("several or none: ask", CarChange.ASK, CarChange.of(0L, true, 0L));
		assertEquals("one car: take it", CarChange.APPLY, CarChange.of(0L, false, BMW));
	}

	@Test
	public void aResetInTheMiddleOfATripKeepsTheAnswer()
	{
		CarSession session = new CarSession();
		session.markAnswered(7L);
		session.clearTaken();
		assertEquals("the trip still knows its car", true, session.isAnswered(7L));
		assertEquals("and the fingerprint is taken again", false, session.isTaken());
	}

	@Test
	public void aNewTripForgetsTheAnswer()
	{
		CarSession session = new CarSession();
		session.markTaken();
		session.markAnswered(7L);
		session.reset();
		assertEquals("the new trip has no car", false, session.isAnswered(7L));
		assertEquals("and its fingerprint is not taken", false, session.isTaken());
	}
}
