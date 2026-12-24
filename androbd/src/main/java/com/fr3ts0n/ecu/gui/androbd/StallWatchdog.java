/*
 * Yaris Monitor - what to do when live data stops arriving
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The watchdog of a slow link.
 * <p>
 * On 24 Dec the live data of trip 09:27 stopped for about a minute and came back
 * only when another screen was opened. The protocol now keeps one command on the
 * line and drops one whose answer was lost, but a link can still go quiet for a
 * longer reason, so the service also watches the answers themselves: if the
 * adapter is connected, the setup is finished, live data is the service and no
 * valid answer arrived for five seconds, the line is given a second of quiet,
 * the stale requests are dropped and exactly one request goes out. Then five,
 * ten and twenty seconds, and after three failures the adapter is set up again
 * without closing the trip, never faster than every twenty seconds.
 * <p>
 * The arithmetic is here, not in the service, so the ladder is checked without a
 * phone.
 */
public final class StallWatchdog
{
	/** no valid live answer for this long is a stall */
	public static final long SILENCE_MS = 5000L;

	/** the line has to be quiet this long before a request may go out */
	public static final long QUIET_MS = 1000L;

	/** how long to wait before the next attempt, after the first, second and third */
	public static final long[] RETRY_MS = {5000L, 10000L, 20000L};

	/** after three failures the adapter is set up again, at most this often */
	public static final long RESET_FLOOR_MS = 20000L;

	/** how many attempts before the adapter is set up again */
	public static final int RESET_AFTER = 3;

	/** what the service has to do now */
	public enum Action
	{
		/** nothing to do: the link is fine, or this is not a live data link */
		NONE,
		/** the silence is long enough, but the line is still busy: wait for quiet */
		WAIT_QUIET,
		/** drop the stale requests and send exactly one */
		SEND_ONE,
		/** set the adapter up again, without closing the trip */
		RESET_ADAPTER
	}

	/** what the service knows, at one tick */
	public static final class State
	{
		/** the adapter is connected */
		public boolean linkUp;
		/** the adapter setup finished and found the ECU */
		public boolean setupDone;
		/** live data is the service the protocol runs */
		public boolean liveService;
		/** the demo is playing: there is no link to watch */
		public boolean demo;
		/** another service is reading: fault codes, freeze frame, vehicle info */
		public boolean otherService;
		/** the user disconnected on purpose */
		public boolean userDisconnected;
		/** when the last valid live answer arrived, 0 when none yet */
		public long lastLiveAnswerMs;
		/**
		 * when the setup finished, 0 while it has not: a connection which never got
		 * an answer is watched from here, so a link that dies right after the setup
		 * is still brought back
		 */
		public long setupDoneAtMs;
		/** when anything arrived from the adapter */
		public long lastRxMs;
		/** a command is on the line and its answer has not arrived yet */
		public boolean commandOutstanding;
	}

	private int attempts;
	private long lastActionMs;
	private long lastResetMs;
	private boolean inStall;
	/** the adapter was set up again during this stall: from then on, twenty seconds */
	private boolean resetDone;

	/** forget everything, for a new connection or a disconnect */
	public void reset()
	{
		attempts = 0;
		lastActionMs = 0L;
		lastResetMs = 0L;
		inStall = false;
		resetDone = false;
	}

	/** @return true while the link is being brought back */
	public boolean isInStall()
	{
		return inStall;
	}

	/** @return how many attempts the current stall has taken */
	public int getAttempts()
	{
		return attempts;
	}

	/**
	 * @param state what the service knows now
	 * @param now the moment
	 * @return what to do now
	 */
	public Action update(State state, long now)
	{
		if (!state.linkUp || state.demo || state.userDisconnected || state.otherService)
		{
			// nothing is being watched: setup, protocol search, a code read, the
			// demo, or the user took the link down himself
			reset();
			return Action.NONE;
		}
		if (!state.setupDone || !state.liveService)
		{
			// the adapter is still being set up, or live data was never asked for
			inStall = false;
			return Action.NONE;
		}
		long lastAnswer = state.lastLiveAnswerMs > 0L
			? state.lastLiveAnswerMs : state.setupDoneAtMs;
		if (lastAnswer <= 0L)
		{
			// the setup has not finished: there is nothing to watch yet
			return Action.NONE;
		}
		long silence = now - lastAnswer;
		if (silence < SILENCE_MS)
		{
			// the link is answering: the next stall starts from zero
			if (inStall)
			{
				inStall = false;
				attempts = 0;
			}
			return Action.NONE;
		}
		inStall = true;
		// an attempt is only due after the wait which belongs to its number
		if (lastActionMs > 0L)
		{
			// five, ten and twenty seconds, and twenty seconds for ever after the
			// adapter was set up again once
			long wait = RESET_FLOOR_MS;
			if (!resetDone && attempts >= 1 && attempts <= RETRY_MS.length)
			{
				wait = RETRY_MS[attempts - 1];
			}
			if (now - lastActionMs < wait)
			{
				return Action.NONE;
			}
		}
		if (state.commandOutstanding)
		{
			// the protocol itself owns a command which is on the line: it has a limit
			// for every kind of command and it drops the one whose answer is lost, so
			// only one place ever decides a recovery and sends
			return Action.NONE;
		}
		if (state.lastRxMs > 0L && now - state.lastRxMs < QUIET_MS)
		{
			// something is still arriving: never send into a busy line
			return Action.WAIT_QUIET;
		}
		if (attempts < RESET_AFTER)
		{
			attempts++;
			lastActionMs = now;
			return Action.SEND_ONE;
		}
		// three attempts failed: set the adapter up again, at a floor of its own
		if (lastResetMs > 0L && now - lastResetMs < RESET_FLOOR_MS)
		{
			return Action.NONE;
		}
		lastResetMs = now;
		lastActionMs = now;
		attempts = 0;
		resetDone = true;
		return Action.RESET_ADAPTER;
	}
}
