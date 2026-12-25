package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * R7: the stall log says what really happened.
 * <p>
 * "recovered" was written when an adapter reset started, because the stalled flag
 * goes off there; the silence in it was measured from the new answer, so it always
 * read about a second; after a reset the last live answer is 0, so the "stall"
 * line showed a huge number; and the last answer was written as raw text, which
 * for service 09 can be the VIN.
 */
public class StallLogLinesTest
{
	@Test
	public void recoveredNeedsANewAnswer()
	{
		StallFacts facts = new StallFacts();
		facts.onStall(10_000L, 9_000L, 0L);
		// a reset takes the stalled flag away, but no answer has come: not recovered
		assertEquals("no new answer, no recovered line", StallFacts.NONE,
			facts.onAnswer(9_000L));
		assertTrue("the silence goes on", facts.isStalled());
		assertTrue("and a new answer ends it", facts.hasNewAnswer(12_000L));
	}

	@Test
	public void theSilenceIsMeasuredFromWhenItBegan()
	{
		StallFacts facts = new StallFacts();
		assertEquals("the silence at the stall line", 1000L,
			facts.onStall(10_000L, 9_000L, 0L));
		// the answers come back three seconds later
		assertEquals("the real length of the silence", 3000L, facts.onAnswer(12_000L));
	}

	@Test
	public void afterAResetTheSilenceStartsAtTheEndOfTheSetup()
	{
		StallFacts facts = new StallFacts();
		// a reset has taken the last live answer away
		assertEquals("measured from the end of the setup, not from zero", 2000L,
			facts.onStall(20_000L, 0L, 18_000L));
	}

	@Test
	public void aVehicleIdIsNeverWritten()
	{
		assertEquals("an answer to service 09 can hold the VIN", "-",
			StallLog.withoutVehicleId("0902", "490201314A4C54313233343536373839"));
		assertEquals("the same for the other 09 requests", "-",
			StallLog.withoutVehicleId("0904", "4904414243"));
		assertEquals("an ordinary answer is kept", "4100BE3FA813",
			StallLog.withoutVehicleId("0100", "4100BE3FA813"));
		assertEquals("the command may already be the next one: the answer says it "
			+ "is a 09 answer by itself", "-",
			StallLog.withoutVehicleId("0100", "490201314A4C54313233343536373839"));
		assertEquals("and an ordinary answer is still kept", "4100BE3FA813",
			StallLog.withoutVehicleId("0100", "4100BE3FA813"));
		String detail = StallLog.detail(StallLog.KIND_STALL, "0902",
			"490201314A4C54313233343536373839", true, 1, "no live answer");
		assertFalse("the line itself holds no vehicle id: " + detail,
			detail.contains("4902"));
	}
}
