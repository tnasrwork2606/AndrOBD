package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The car questions which are still open, and the text they are kept in.
 * <p>
 * His review: the question was lost on a disconnect, so the trip stayed on the
 * wrong car. It is kept in the database now, one entry per trip, and it must move
 * the trip it was asked for, not the trip of now.
 */
public class CarQuestionTest
{
	/** a real fingerprint: the protocol, then the three answers with | and = */
	private static final String FINGERPRINT = "6|00=BE3EA813|20=9005B015|40=7ADC0001";

	@Test
	public void whatIsKeptCanBeReadBack()
	{
		CarQuestion question = new CarQuestion();
		question.add(7L, 1_700_000_000_000L, FINGERPRINT);
		CarQuestion back = CarQuestion.parse(question.format());
		assertEquals("one question", 1, back.size());
		CarQuestion.Entry entry = back.first();
		assertEquals("the trip", 7L, entry.tripId);
		assertEquals("when it started", 1_700_000_000_000L, entry.startedMs);
		assertEquals("and the car which asked", FINGERPRINT, entry.fingerprint);
	}

	@Test
	public void severalTripsKeepTheirOwnQuestion()
	{
		CarQuestion question = new CarQuestion();
		question.add(7L, 1000L, FINGERPRINT);
		question.add(9L, 2000L, "7|00=88180011|20=-|40=-");
		assertEquals("two questions", 2, question.size());
		assertEquals("the newest trip is asked first", 9L, question.first().tripId);

		assertTrue("the older trip had a question", question.remove(7L));
		assertFalse("and it is gone", question.remove(7L));
		CarQuestion back = CarQuestion.parse(question.format());
		assertEquals("one is left", 1, back.size());
		assertEquals("the newer one", 9L, back.first().tripId);
		assertEquals("with its own fingerprint", "7|00=88180011|20=-|40=-",
			back.first().fingerprint);
	}

	@Test
	public void theSameTripIsNotAskedTwice()
	{
		CarQuestion question = new CarQuestion();
		question.add(7L, 1000L, FINGERPRINT);
		question.add(7L, 1000L, "6|00=BE3EA813|20=-|40=-");
		assertEquals("one entry for one trip", 1, question.size());
		assertEquals("the latest answer", "6|00=BE3EA813|20=-|40=-", question.first().fingerprint);
	}

	@Test
	public void aTripCanBeLookedUp()
	{
		CarQuestion question = new CarQuestion();
		question.add(7L, 1000L, FINGERPRINT);
		assertEquals("its own entry", FINGERPRINT, question.of(7L).fingerprint);
		assertNull("and nothing for another trip", question.of(8L));
	}

	@Test
	public void nothingKeptIsNoQuestion()
	{
		assertTrue(CarQuestion.parse(null).isEmpty());
		assertTrue(CarQuestion.parse("").isEmpty());
		assertTrue(CarQuestion.parse("   ").isEmpty());
		assertEquals("and nothing is written", "", CarQuestion.parse(null).format());
	}

	@Test
	public void aLineWhichCannotBeReadIsDropped()
	{
		CarQuestion question = CarQuestion.parse("not a question\n"
			+ "7\t1000\t" + FINGERPRINT + "\n"
			+ "x\ty\tz\n");
		assertEquals("only the readable line is kept", 1, question.size());
		assertEquals("and it is the right one", 7L, question.first().tripId);
	}

	@Test
	public void aFingerprintKeepsEverythingItHolds()
	{
		String longOne = FINGERPRINT + "\t" + "extra";
		CarQuestion question = new CarQuestion();
		question.add(3L, 5L, longOne);
		assertEquals("the whole fingerprint", longOne,
			CarQuestion.parse(question.format()).first().fingerprint);
	}
}
