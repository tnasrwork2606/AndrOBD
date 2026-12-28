/*
 * Yaris Monitor - what the stall log says, away from the service
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The numbers of a stall, kept apart from the service so they can be tested.
 * <p>
 * Three things were wrong with the lines: "recovered" was written when an adapter
 * reset started, because the stalled flag goes off there; the silence in it was
 * measured from the new answer, so it always read about a second; and after a
 * reset the last live answer is 0, so the "stall" line showed a huge number.
 */
public final class StallFacts
{
	/** nothing is stalled, or no new answer arrived */
	public static final long NONE = -1L;

	/** when the silence began, NONE when nothing is stalled */
	private long fromMs = NONE;

	/** the last live answer when the silence began */
	private long answerAtStallMs;

	/**
	 * The answers have stopped.
	 *
	 * @param now the moment
	 * @param lastLiveAnswerMs the last live answer, 0 when there has been none
	 * @param setupDoneAtMs when the setup finished, 0 when it has not
	 * @return how long the silence is, for the log line
	 */
	public long onStall(long now, long lastLiveAnswerMs, long setupDoneAtMs)
	{
		return onStall(now, lastLiveAnswerMs, setupDoneAtMs, 0L);
	}

	/**
	 * The answers have stopped, and he has just come back to the live screens.
	 * <p>
	 * Coming back from another screen is not a silence of the car: that screen was
	 * reading its own service, so live data was not being asked for. The silence
	 * of a return is counted from the moment live data was asked for again, which
	 * is why the line said 61926 ms on 27 Dec when the real silence was three
	 * seconds long.
	 *
	 * @param now the moment
	 * @param lastLiveAnswerMs the last live answer, 0 when there has been none
	 * @param setupDoneAtMs when the setup finished, 0 when it has not
	 * @param liveAskedAgainMs when live data was asked for again after another
	 *                         service, 0 when it was not
	 * @return how long the silence is, for the log line
	 */
	public long onStall(long now, long lastLiveAnswerMs, long setupDoneAtMs,
	                    long liveAskedAgainMs)
	{
		if (fromMs != NONE)
		{
			// a stall which goes on through a reset stays one stall: its first start
			// is what the line says, and no second line is written
			return Math.max(0L, now - fromMs);
		}
		if (liveAskedAgainMs > 0L && liveAskedAgainMs >= lastLiveAnswerMs)
		{
			// he came back to the live screens: the silence starts there
			fromMs = liveAskedAgainMs;
		}
		else if (lastLiveAnswerMs > 0L)
		{
			// from the last answer of the car
			fromMs = lastLiveAnswerMs;
		}
		else if (setupDoneAtMs > 0L)
		{
			// a reset takes the last answer away: measure from the end of the setup
			fromMs = setupDoneAtMs;
		}
		else
		{
			fromMs = now;
		}
		answerAtStallMs = lastLiveAnswerMs;
		return Math.max(0L, now - fromMs);
	}

	/**
	 * @param lastLiveAnswerMs the last live answer now
	 * @return true when a new answer arrived since the silence began
	 */
	public boolean hasNewAnswer(long lastLiveAnswerMs)
	{
		return fromMs != NONE && lastLiveAnswerMs > answerAtStallMs;
	}

	/**
	 * The answers are back.
	 *
	 * @param lastLiveAnswerMs the last live answer now
	 * @return how long the silence really was, NONE when no new answer arrived
	 */
	public long onAnswer(long lastLiveAnswerMs)
	{
		if (!hasNewAnswer(lastLiveAnswerMs))
		{
			return NONE;
		}
		long length = lastLiveAnswerMs - fromMs;
		fromMs = NONE;
		answerAtStallMs = lastLiveAnswerMs;
		return Math.max(0L, length);
	}

	/** @return true while the answers are still missing */
	public boolean isStalled()
	{
		return fromMs != NONE;
	}

	/** forget everything: a new connection */
	public void reset()
	{
		fromMs = NONE;
		answerAtStallMs = 0L;
	}
}
