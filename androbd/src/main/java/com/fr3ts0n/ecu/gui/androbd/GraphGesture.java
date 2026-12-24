/*
 * Yaris Monitor - the finger movements of the trip graph, as numbers
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * What a finger does to the window of time the graph shows: one finger drags
 * it, two fingers pinch it around the point between them, and a finger which
 * barely moved is a tap.
 * <p>
 * The arithmetic is here, not in the view, so it is checked without a phone: a
 * pinch which is followed by one finger lifting has to keep the zoom and go on
 * dragging from the finger which is still down, and the window never goes
 * further than the trip plus {@link #OVERSCROLL_MS} around it.
 */
public final class GraphGesture
{
	/** the shortest window which can be zoomed into: ten seconds */
	public static final long MIN_WINDOW_MS = 10000L;

	/** how far outside the trip the window may be dragged or zoomed */
	public static final long OVERSCROLL_MS = 60000L;

	private GraphGesture()
	{
		// static use only
	}

	/**
	 * @param fromMs where the window would start
	 * @param windowMs how wide it is
	 * @param tripFromMs the first moment of the trip
	 * @param tripToMs the last moment of the trip
	 * @return the start and the end of the window, kept inside the trip plus the
	 *         room around it
	 */
	public static long[] clampWindow(long fromMs, long windowMs, long tripFromMs,
	                                 long tripToMs)
	{
		long window = Math.max(MIN_WINDOW_MS, windowMs);
		long lowest = Math.min(tripFromMs, tripToMs) - OVERSCROLL_MS;
		long highest = Math.max(tripFromMs, tripToMs) + OVERSCROLL_MS;
		long start = fromMs;
		if (start < lowest)
		{
			start = lowest;
		}
		if (start + window > highest)
		{
			start = Math.max(lowest, highest - window);
		}
		return new long[]{start, start + window};
	}

	/**
	 * One finger dragging the window: the moment under the finger stays under it.
	 *
	 * @param downFromMs the start of the window when the finger went down
	 * @param downToMs the end of the window when the finger went down
	 * @param dxPx how far the finger moved, in pixels
	 * @param plotWidthPx the width of the plot area, where the time is drawn
	 * @param tripFromMs the first moment of the trip
	 * @param tripToMs the last moment of the trip
	 * @return the start and the end of the new window
	 */
	public static long[] windowAfterDrag(long downFromMs, long downToMs, float dxPx,
	                                     float plotWidthPx, long tripFromMs, long tripToMs)
	{
		long window = Math.max(1L, downToMs - downFromMs);
		float width = Math.max(1f, plotWidthPx);
		long shift = (long) (-dxPx * window / width);
		return clampWindow(downFromMs + shift, window, tripFromMs, tripToMs);
	}

	/**
	 * Two fingers pinching: the moment between them stays where it is.
	 *
	 * @param pinchFromMs the start of the window when the second finger went down
	 * @param pinchToMs the end of the window when the second finger went down
	 * @param focusMs the moment between the two fingers
	 * @param spanFromPx the distance between the fingers when they went down
	 * @param spanToPx the distance between them now
	 * @param tripFromMs the first moment of the trip
	 * @param tripToMs the last moment of the trip
	 * @return the start and the end of the new window
	 */
	public static long[] windowAfterPinch(long pinchFromMs, long pinchToMs, long focusMs,
	                                      float spanFromPx, float spanToPx,
	                                      long tripFromMs, long tripToMs)
	{
		long window = Math.max(1L, pinchToMs - pinchFromMs);
		if (spanFromPx <= 1f || spanToPx <= 1f)
		{
			return clampWindow(pinchFromMs, window, tripFromMs, tripToMs);
		}
		long zoomed = Math.max(MIN_WINDOW_MS,
			(long) (window * (spanFromPx / spanToPx)));
		long start = focusMs
			- (long) ((double) (focusMs - pinchFromMs) * zoomed / Math.max(1L, window));
		return clampWindow(start, zoomed, tripFromMs, tripToMs);
	}

	/**
	 * @param dxPx how far the finger moved sideways
	 * @param dyPx how far it moved up or down
	 * @param slopPx the touch slop of the system
	 * @return true when the finger stayed inside the slop: a tap, not a drag
	 */
	public static boolean isTap(float dxPx, float dyPx, int slopPx)
	{
		return Math.abs(dxPx) <= slopPx && Math.abs(dyPx) <= slopPx;
	}

	/**
	 * When one of two fingers lifts, the drag starts again from the other one,
	 * so the next move does not undo the zoom.
	 *
	 * @param liftedIndex which finger lifted
	 * @param x0 the first finger, sideways
	 * @param x1 the second finger, sideways
	 * @return where the finger which is still down is
	 */
	public static float remainingX(int liftedIndex, float x0, float x1)
	{
		return liftedIndex == 0 ? x1 : x0;
	}

	/**
	 * @param liftedIndex which finger lifted
	 * @param y0 the first finger, up and down
	 * @param y1 the second finger, up and down
	 * @return where the finger which is still down is
	 */
	public static float remainingY(int liftedIndex, float y0, float y1)
	{
		return liftedIndex == 0 ? y1 : y0;
	}
}
