package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.SupportedPids;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * One connection, one car: a new connection forgets the car before it, and a short
 * reconnect inside the same trip neither asks again nor moves the trip.
 */
public class CarSessionTest
{
	@Before
	public void setUp()
	{
		SupportedPids.reset();
	}

	@After
	public void tearDown()
	{
		SupportedPids.reset();
	}

	@Test
	public void aNewConnectionForgetsTheCarBefore()
	{
		CarSession session = new CarSession();
		// the BMW was recognised and its answer is in
		SupportedPids.note(0x00, "7E8", 0xBE3EA813L);
		session.markTaken();
		session.markAnswered(7L);
		assertTrue(session.isTaken());
		assertTrue(session.isAnswered(7L));

		// the adapter is moved to the Honda: a new connection starts from nothing
		SupportedPids.reset();
		session.reset();
		assertFalse("the taken flag is cleared", session.isTaken());
		assertFalse("the old trip is forgotten", session.isAnswered(7L));
		assertEquals(0L, session.answeredTripId());
		assertTrue("the BMW's answers are gone", SupportedPids.addresses().isEmpty());

		// and the Honda's own answer is what is used now
		SupportedPids.note(0x00, "7E8", 0x983BA013L);
		assertEquals("983BA013", SupportedPids.answer(0x00, "7E8"));
	}

	@Test
	public void aShortReconnectInsideTheSameTripDoesNotAskAgain()
	{
		CarSession session = new CarSession();
		session.markAnswered(12L);
		// the link dropped and came back inside trip 12: the car is settled
		assertTrue(session.isAnswered(12L));
		// a new trip asks again
		assertFalse(session.isAnswered(13L));
	}

	@Test
	public void aNewServiceInTheSameProcessStartsClean()
	{
		CarSession first = new CarSession();
		first.markTaken();
		first.markAnswered(3L);
		// the service stops and starts again: a new session object, nothing carried
		CarSession second = new CarSession();
		assertFalse(second.isTaken());
		assertFalse(second.isAnswered(3L));
	}
}
