/*
 * Yaris Monitor - when a car which cannot be recognised is asked about
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * His point 4 after b14: a car whose 0100 answer, whose protocol or whose fingerprint is
 * missing never asked him anything - two of those tried again for ever and the third returned
 * silently. After the wait every one of them asks, through the same question.
 */
final class FingerprintWait
{
	/** how long the app tries to recognise the car before it asks */
	static final long WAIT_MS = 20000L;

	private FingerprintWait()
	{
	}

	/**
	 * @param nowMs the moment
	 * @param firstTryMs when the recognition was first tried, 0 when it has not begun
	 * @return true when the app has waited long enough to ask instead of trying again
	 */
	static boolean askNow(long nowMs, long firstTryMs)
	{
		return firstTryMs > 0L && nowMs - firstTryMs > WAIT_MS;
	}
}
