package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Coming back to the live screens is not a stall of the car.
 * <p>
 * His log of 27 Dec, word for word: "stall; no live answer for 61926 ms", then
 * "live data back after 64864 ms". He was on another screen for that minute and
 * live data was back about three seconds after he returned. The other screen
 * reads its own service, so live data is not asked for while it is open, and
 * the silence has to be counted from the moment live data is asked for again.
 * <p>
 * The numbers here are his: the last answer at T, the return 61926 ms later,
 * the answer which came back 2938 ms after that.
 */
public class LiveDataReturnTest
{
	/** the last live answer before he opened the other screen */
	private static final long LAST_ANSWER = 1_000_000L;
	/** the moment live data was asked for again: 61926 ms after the last answer */
	private static final long RETURN = LAST_ANSWER + 61_926L;
	/** the answer which came back 64864 ms after the last answer */
	private static final long ANSWER_BACK = LAST_ANSWER + 64_864L;

	@Test
	public void theMinuteOnTheOtherScreenIsNotAStall()
	{
		assertFalse("three seconds after the return the data is back, not stalled",
			LiveDataPolicy.isLiveDataStalled(true, true, false,
				LiveDataPolicy.SERVICE_DATA, LAST_ANSWER, 0L, RETURN, ANSWER_BACK));
	}

	@Test
	public void nothingIsStalledInTheFirstSixSecondsOfAReturn()
	{
		for (long after = 0L; after <= LiveDataPolicy.RETURN_GRACE_MS; after += 500L)
		{
			assertFalse("no stall " + after + " ms after the return",
				LiveDataPolicy.isLiveDataStalled(true, true, false,
					LiveDataPolicy.SERVICE_DATA, LAST_ANSWER, 0L, RETURN, RETURN + after));
		}
		assertTrue("a silence which goes on after the six seconds is found",
			LiveDataPolicy.isLiveDataStalled(true, true, false,
				LiveDataPolicy.SERVICE_DATA, LAST_ANSWER, 0L, RETURN,
				RETURN + LiveDataPolicy.RETURN_GRACE_MS + 1L));
	}

	@Test
	public void aRealSilenceIsStillFound()
	{
		// no return: the answers stopped while live data was being asked for
		assertFalse("five seconds of silence is not a stall yet",
			LiveDataPolicy.isLiveDataStalled(true, true, false,
				LiveDataPolicy.SERVICE_DATA, LAST_ANSWER, 0L, 0L,
				LAST_ANSWER + LiveDataPolicy.SILENCE_MS));
		assertTrue("one millisecond more is",
			LiveDataPolicy.isLiveDataStalled(true, true, false,
				LiveDataPolicy.SERVICE_DATA, LAST_ANSWER, 0L, 0L,
				LAST_ANSWER + LiveDataPolicy.SILENCE_MS + 1L));
	}

	@Test
	public void anAnswerAfterAReturnCountsAsAnAnswerAgain()
	{
		// the answers came back after the return: the next silence is a real one and
		// is counted from that answer, not from the return
		long answered = RETURN + 2_938L;
		assertFalse("an answer a moment ago is not a stall",
			LiveDataPolicy.isLiveDataStalled(true, true, false,
				LiveDataPolicy.SERVICE_DATA, answered, 0L, 0L, answered + 100L));
		assertTrue("and its own silence is found five seconds later",
			LiveDataPolicy.isLiveDataStalled(true, true, false,
				LiveDataPolicy.SERVICE_DATA, answered, 0L, 0L,
				answered + LiveDataPolicy.SILENCE_MS + 1L));
	}

	@Test
	public void theStallLineCountsFromTheReturnNotFromTheOldAnswer()
	{
		StallFacts facts = new StallFacts();
		assertFalse("nothing is stalled before the return", facts.isStalled());
		long silence = facts.onStall(RETURN + 6_100L, LAST_ANSWER, 0L, RETURN);
		assertEquals("the line says six seconds, not the sixty-two of the old answer",
			6_100L, silence);
		assertTrue("and the stall is on", facts.isStalled());
		assertEquals("the silence goes on until the answer comes back",
			9_000L, facts.onAnswer(RETURN + 9_000L));
		assertFalse("then it is over", facts.isStalled());
	}

	@Test
	public void theAnswersWhichComeBackAfterAReturnWriteNoLine()
	{
		StallFacts facts = new StallFacts();
		// the answer arrives three seconds after the return, and no stall was found:
		// there is no recovery line to write either
		assertEquals("no recovery line without a stall line",
			StallFacts.NONE, facts.onAnswer(ANSWER_BACK));
		assertFalse("and nothing was ever stalled", facts.isStalled());
	}

	@Test
	public void theOtherScreensStillHaveNoStallOfTheirOwn()
	{
		assertFalse("a fault code read is not a live data stall",
			LiveDataPolicy.isLiveDataStalled(true, true, false,
				LiveDataPolicy.SERVICE_READ_CODES, LAST_ANSWER, 0L, RETURN, ANSWER_BACK));
		assertFalse("and neither is a link which is down",
			LiveDataPolicy.isLiveDataStalled(false, true, false,
				LiveDataPolicy.SERVICE_DATA, LAST_ANSWER, 0L, RETURN, ANSWER_BACK));
	}
}
