/*
 * Yaris Monitor - what a dashboard gauge shows when the answers have stopped
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * A gauge whose answers have stopped shows nothing, not zero.
 * <p>
 * Zero is a reading: it says the car reported it. While the link is up and the
 * answers are missing, the last numbers are from before the silence, so the gauge
 * writes the same sign the cockpit pages write, greys out, and the needle stays
 * where the last real reading put it instead of being driven to a value the car
 * never sent.
 */
public final class GaugeDisplay
{
	/** what a gauge writes while its answers have stopped */
	public static final String NO_VALUE = "--";

	/** how much a gauge is dimmed while its answers have stopped */
	public static final float INACTIVE_ALPHA = 0.45f;

	private GaugeDisplay()
	{
		// static use only
	}

	/**
	 * @param stalled true while the answers have stopped
	 * @param formatted the text the reading would be written as
	 * @return what the gauge writes
	 */
	public static CharSequence textFor(boolean stalled, String formatted)
	{
		return stalled ? NO_VALUE : formatted;
	}

	/**
	 * @param stalled true while the answers have stopped
	 * @param value the reading
	 * @return the value the needle may be moved to, NaN when it must stay where it
	 *         is: nothing the car did not report is ever shown as a reading
	 */
	public static float needleFor(boolean stalled, float value)
	{
		return stalled ? Float.NaN : value;
	}

	/**
	 * A gauge of its own: after the answers come back, the ones which have not been
	 * answered again still show nothing. One flag for the whole page showed every
	 * gauge at once, with the numbers and the needles from before the silence.
	 *
	 * @param stalled true while the answers have stopped
	 * @param answeredAtMs when this gauge's own PID last answered, -1 when never
	 * @param freshSinceMs the moment the answers came back
	 * @return true while this gauge shows nothing
	 */
	public static boolean stalledFor(boolean stalled, long answeredAtMs, long freshSinceMs)
	{
		return stalled || answeredAtMs < freshSinceMs;
	}

	/**
	 * @param stalled true while the answers have stopped
	 * @return true while the gauge may draw its needle: a needle which stays while
	 *         nothing is live still points at an old reading
	 */
	public static boolean needleVisible(boolean stalled)
	{
		return !stalled;
	}

	/**
	 * @param stalled true while the answers have stopped
	 * @return how strongly the gauge is drawn: dimmed while nothing is live
	 */
	public static float alphaFor(boolean stalled)
	{
		return stalled ? INACTIVE_ALPHA : 1f;
	}
}
