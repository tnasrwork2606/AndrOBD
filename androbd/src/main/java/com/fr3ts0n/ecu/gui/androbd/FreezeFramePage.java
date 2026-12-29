/*
 * Yaris Monitor - what the Freeze Frames page says when the car has no frame
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * His review of 1383992a, point 7: the Freeze Frames page said nothing at all when the
 * car had no frame stored, and nothing when the car did not answer either, so the page
 * looked the same in both cases and in the case where the values were still on their
 * way.
 */
final class FreezeFramePage
{
	/** the car answered the frame request and has no frame stored */
	static final String NO_FRAME = "No freeze frame stored";

	/** the car said nothing at all */
	static final String NO_ANSWER = "No answer";

	/** the frame was asked and nothing has come back yet */
	static final String READING = "Reading...";

	/** how long the page waits for an answer before it says that none came */
	static final long ANSWER_WAIT_MS = 10000L;

	private FreezeFramePage()
	{
	}

	/**
	 * @param valuesArrived true when the frame's values have arrived
	 * @param answered true when the car answered the frame request, NO DATA included
	 * @param askedAtMs when the page asked for the frame, 0 when it has not asked yet
	 * @param nowMs the moment
	 * @return the line the page shows above the values, empty when the values are there
	 */
	static String line(boolean valuesArrived, boolean answered, long askedAtMs, long nowMs)
	{
		if (valuesArrived)
		{
			// the values are the page
			return "";
		}
		if (answered)
		{
			// it answered and the frame is not there: NO DATA means no frame stored
			return NO_FRAME;
		}
		if (askedAtMs > 0L && nowMs - askedAtMs >= ANSWER_WAIT_MS)
		{
			// his ten second rule: the page is over, so the car did not answer
			return NO_ANSWER;
		}
		return READING;
	}
}
