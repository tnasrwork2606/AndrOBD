package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Items 9 and 10 of his review: a pinch is not undone when one finger lifts, a
 * tap uses the system touch slop, and the window never goes further than the
 * trip plus the room around it.
 * <p>
 * The arithmetic of the fingers is checked here without a phone, on the same
 * class the view calls.
 */
public class GraphGestureTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long MINUTE = 60000L;
	private static final long HOUR = 60L * MINUTE;

	/** a phone screen in portrait */
	private static final float WIDTH = 1080f;

	@Test
	public void aPinchZoomsAroundTheMomentBetweenTheFingers()
	{
		long focus = START + 30L * MINUTE;
		long[] window = GraphGesture.windowAfterPinch(START, START + 2L * HOUR, focus,
			100f, 400f, START, START + 2L * HOUR);

		assertEquals("the window is a quarter as wide", 30L * MINUTE, window[1] - window[0]);
		// the moment between the fingers stays where it was on the screen
		float before = (float) (focus - START) / (2f * HOUR);
		float after = (float) (focus - window[0]) / (float) (window[1] - window[0]);
		assertEquals("the pinch keeps its focus", before, after, 0.001f);
	}

	@Test
	public void liftingOneFingerKeepsTheZoomAndGoesOnFromTheOtherOne()
	{
		long[] zoomed = GraphGesture.windowAfterPinch(START, START + 2L * HOUR,
			START + 30L * MINUTE, 100f, 400f, START, START + 2L * HOUR);

		// the finger at x = 200 lifts, the one at x = 600 stays where it is
		int lifted = 0;
		float remainingX = GraphGesture.remainingX(lifted, 200f, 600f);
		assertEquals("the drag starts from the finger which is still down", 600f,
			remainingX, 0.01f);

		// that finger does not move: the window must not change at all
		long[] still = GraphGesture.windowAfterDrag(zoomed[0], zoomed[1], 0f, WIDTH,
			START, START + 2L * HOUR);
		assertEquals("a finger which did not move does not undo the zoom", zoomed[0],
			still[0]);
		assertEquals(zoomed[1], still[1]);

		// and a small move goes on from the zoomed window, not from the old one
		long[] moved = GraphGesture.windowAfterDrag(zoomed[0], zoomed[1], 54f, WIDTH,
			START, START + 2L * HOUR);
		long expected = zoomed[0] - (long) (54f * (zoomed[1] - zoomed[0]) / WIDTH);
		assertEquals("the drag moves the window it sees, not the window before the pinch",
			expected, moved[0]);
		assertEquals("and it keeps its width", zoomed[1] - zoomed[0], moved[1] - moved[0]);
	}

	@Test
	public void theWindowStopsAtTheTripPlusTheRoomAroundIt()
	{
		long[] left = GraphGesture.clampWindow(START - 10L * HOUR, HOUR, START,
			START + HOUR);
		assertEquals("the window stops at the room before the trip",
			START - GraphGesture.OVERSCROLL_MS, left[0]);
		long[] right = GraphGesture.clampWindow(START + 10L * HOUR, HOUR, START,
			START + HOUR);
		assertEquals("the window stops at the room after the trip",
			START + HOUR + GraphGesture.OVERSCROLL_MS - HOUR, right[0]);
		long[] tooWide = GraphGesture.clampWindow(START, 10L * HOUR, START, START + HOUR);
		assertEquals("a window which cannot fit is placed as far right as it may go",
			START - GraphGesture.OVERSCROLL_MS, tooWide[0]);
		assertTrue("and it is never narrower than ten seconds",
			GraphGesture.clampWindow(START, 1L, START, START + HOUR)[1]
				- GraphGesture.clampWindow(START, 1L, START, START + HOUR)[0]
				>= GraphGesture.MIN_WINDOW_MS);
	}

	@Test
	public void aTapIsMeasuredWithTheTouchSlopOfTheSystem()
	{
		int slop = 24;
		assertTrue("no movement is a tap", GraphGesture.isTap(0f, 0f, slop));
		assertTrue("a small shake is still a tap", GraphGesture.isTap(20f, -18f, slop));
		assertFalse("a drag sideways is not a tap", GraphGesture.isTap(25f, 0f, slop));
		assertFalse("a drag up the screen is not a tap", GraphGesture.isTap(0f, 30f, slop));
	}
}
