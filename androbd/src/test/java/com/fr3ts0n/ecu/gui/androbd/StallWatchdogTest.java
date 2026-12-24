package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The watchdog of a slow link, item 3 of the review: five seconds of silence,
 * a second of quiet, one request, then five, ten and twenty seconds, then the
 * adapter is set up again, and never faster than every twenty seconds after
 * that. It must not act while the adapter is being set up, during a code read,
 * in the demo, or after the user disconnected.
 */
public class StallWatchdogTest
{
	private static final long START = 1_700_000_000_000L;

	private StallWatchdog watchdog;

	private StallWatchdog.State state(long lastAnswerMs, long lastRxMs)
	{
		StallWatchdog.State state = new StallWatchdog.State();
		state.linkUp = true;
		state.setupDone = true;
		state.liveService = true;
		state.lastLiveAnswerMs = lastAnswerMs;
		state.lastRxMs = lastRxMs;
		return state;
	}

	@Test
	public void fiveSecondsOfSilenceSendsOneRequestAfterAQuietSecond()
	{
		watchdog = new StallWatchdog();
		long lastAnswer = START;
		// answers were arriving until now
		assertEquals(StallWatchdog.Action.NONE,
			watchdog.update(state(lastAnswer, START + 4000L), START + 4000L));
		// four seconds of silence is not a stall yet
		assertEquals(StallWatchdog.Action.NONE,
			watchdog.update(state(lastAnswer, lastAnswer), lastAnswer + 4000L));
		// five seconds are, but something arrived a fifth of a second ago
		assertEquals(StallWatchdog.Action.WAIT_QUIET,
			watchdog.update(state(lastAnswer, lastAnswer + 4800L), lastAnswer + 5000L));
		// the line is quiet for a second: exactly one request goes out
		assertEquals(StallWatchdog.Action.SEND_ONE,
			watchdog.update(state(lastAnswer, lastAnswer + 4800L), lastAnswer + 5900L));
		assertTrue("the link is being brought back", watchdog.isInStall());
	}

	@Test
	public void theAttemptsFollowFiveTenAndTwentySeconds()
	{
		watchdog = new StallWatchdog();
		long lastAnswer = START;
		long quiet = lastAnswer;
		assertEquals(StallWatchdog.Action.SEND_ONE,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 5000L));
		// not again before five seconds
		assertEquals(StallWatchdog.Action.NONE,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 6000L));
		assertEquals(StallWatchdog.Action.SEND_ONE,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 10000L));
		assertEquals(StallWatchdog.Action.NONE,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 12000L));
		assertEquals(StallWatchdog.Action.SEND_ONE,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 20000L));
		// three attempts are done: after twenty more seconds the adapter is set up
		assertEquals(StallWatchdog.Action.NONE,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 35000L));
		assertEquals(StallWatchdog.Action.RESET_ADAPTER,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 40000L));
		// and never faster than every twenty seconds after that: fifteen seconds
		// after the reset is too early, twenty is allowed
		assertEquals(StallWatchdog.Action.NONE,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 55000L));
		assertEquals(StallWatchdog.Action.SEND_ONE,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 60000L));
		assertEquals("and again only after twenty more seconds",
			StallWatchdog.Action.NONE,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 75000L));
		assertEquals(StallWatchdog.Action.SEND_ONE,
			watchdog.update(state(lastAnswer, quiet), lastAnswer + 80000L));
	}

	@Test
	public void anAnswerEndsTheStallAndStartsTheNextOneFromZero()
	{
		watchdog = new StallWatchdog();
		long lastAnswer = START;
		assertEquals(StallWatchdog.Action.SEND_ONE,
			watchdog.update(state(lastAnswer, lastAnswer), lastAnswer + 5000L));
		// an answer arrives: the stall is over
		long answered = lastAnswer + 6000L;
		assertEquals(StallWatchdog.Action.NONE,
			watchdog.update(state(answered, answered), answered + 100L));
		assertFalse("the link is back", watchdog.isInStall());
		assertEquals("and the count starts again", 0, watchdog.getAttempts());
	}

	@Test
	public void theWatchdogWaitsWhileTheAdapterIsBeingSetUpOrAnotherServiceReads()
	{
		watchdog = new StallWatchdog();
		long lastAnswer = START;
		StallWatchdog.State state = state(lastAnswer, lastAnswer);
		state.setupDone = false;
		assertEquals("during the adapter setup", StallWatchdog.Action.NONE,
			watchdog.update(state, lastAnswer + 30000L));

		state = state(lastAnswer, lastAnswer);
		state.otherService = true;
		assertEquals("during a fault code read", StallWatchdog.Action.NONE,
			watchdog.update(state, lastAnswer + 30000L));

		state = state(lastAnswer, lastAnswer);
		state.demo = true;
		assertEquals("in the demo", StallWatchdog.Action.NONE,
			watchdog.update(state, lastAnswer + 30000L));

		state = state(lastAnswer, lastAnswer);
		state.userDisconnected = true;
		assertEquals("after the user disconnected", StallWatchdog.Action.NONE,
			watchdog.update(state, lastAnswer + 30000L));

		state = state(lastAnswer, lastAnswer);
		state.liveService = false;
		assertEquals("while another service is the current one", StallWatchdog.Action.NONE,
			watchdog.update(state, lastAnswer + 30000L));

		state = state(lastAnswer, lastAnswer);
		state.linkUp = false;
		assertEquals("with no link", StallWatchdog.Action.NONE,
			watchdog.update(state, lastAnswer + 30000L));
	}

	@Test
	public void onlyOnePlaceDecidesARecovery()
	{
		watchdog = new StallWatchdog();
		long lastAnswer = START;
		StallWatchdog.State state = state(lastAnswer, lastAnswer);
		// the protocol has a command on the line, and its own limit is due at the
		// same moment: the protocol owns it, so the watchdog does not send too
		state.commandOutstanding = true;
		assertEquals("the protocol owns the command on the line",
			StallWatchdog.Action.NONE,
			watchdog.update(state, lastAnswer + StallWatchdog.SILENCE_MS));
		// once the protocol has dropped it, the line is free and the watchdog may act
		state.commandOutstanding = false;
		assertEquals(StallWatchdog.Action.SEND_ONE,
			watchdog.update(state, lastAnswer + StallWatchdog.SILENCE_MS + 2000L));
	}

	@Test
	public void noAnswerYetIsNotAStall()
	{
		watchdog = new StallWatchdog();
		assertEquals("a fresh connection is not a stall", StallWatchdog.Action.NONE,
			watchdog.update(state(0L, START), START + 60000L));
	}
}
