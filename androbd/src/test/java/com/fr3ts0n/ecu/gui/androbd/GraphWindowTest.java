package com.fr3ts0n.ecu.gui.androbd;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * The graph keeps the whole trip reachable after the variables change.
 * <p>
 * The bug: every setData moved the zoom limits to whatever window was passed with
 * the new data, and the variable change passes the window that is on screen. Zoom in
 * on a trip, change the variables, and the limits became the zoomed window: the rest
 * of the trip could not be reached any more, neither by zooming out nor by dragging.
 */
public class GraphWindowTest
{
	private static final long MIN = 60_000L;

	/** a trip of two hours, as a real one */
	private static final long TRIP_START = 1_700_000_000_000L;
	private static final long TRIP_END = TRIP_START + 120 * MIN;

	private static GraphWindow loadedTrip()
	{
		GraphWindow window = new GraphWindow();
		window.setTripLimits(TRIP_START, TRIP_END);
		window.setData(TRIP_START, TRIP_END);
		return window;
	}

	@Test
	public void changingTheVariablesAfterAZoomKeepsTheWholeTripReachable()
	{
		GraphWindow window = loadedTrip();

		// zoom in to twenty minutes in the middle of the trip
		long from = TRIP_START + 50 * MIN;
		long to = TRIP_START + 70 * MIN;
		window.setWindow(from, to);

		// change the variables: the graph reloads the strips for the window on screen
		// and hands that window back with the new data, as the activity does
		window.setData(window.fromMs(), window.toMs());

		assertEquals("the window stays where the driver put it", from, window.fromMs());
		assertEquals(to, window.toMs());
		assertEquals("the limits are still the whole trip", TRIP_START, window.tripFromMs());
		assertEquals(TRIP_END, window.tripToMs());

		// and the whole trip can be reached again
		long[] whole = GraphGesture.clampWindow(TRIP_START, TRIP_END - TRIP_START,
				window.tripFromMs(), window.tripToMs());
		assertEquals(TRIP_START, whole[0]);
		assertEquals(TRIP_END, whole[1]);
	}

	@Test
	public void aFirstLoadTakesItsLimitsFromTheData()
	{
		GraphWindow window = new GraphWindow();
		window.setData(TRIP_START, TRIP_END);

		assertEquals(TRIP_START, window.tripFromMs());
		assertEquals(TRIP_END, window.tripToMs());
	}

	@Test
	public void aNewTripTakesNewLimits()
	{
		GraphWindow window = loadedTrip();
		long otherStart = TRIP_START + 24 * 60 * MIN;
		long otherEnd = otherStart + 40 * MIN;

		window.setTripLimits(otherStart, otherEnd);
		window.setData(otherStart, otherEnd);

		assertEquals(otherStart, window.tripFromMs());
		assertEquals(otherEnd, window.tripToMs());
	}
}
