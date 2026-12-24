package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Item 1 of his review: a mark, the reading it points at and the moment under
 * the finger have to be at the same place, on every screen and at every zoom,
 * and nothing may be drawn under the scale numbers.
 * <p>
 * The check runs on the real painter at the three screens he named, so a
 * second time-to-x function cannot come back without this failing.
 */
public class GraphAlignmentTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long MINUTE = 60000L;

	/** the colour of the one strip, so its shapes can be told apart */
	private static final int CURVE = 0xFF00FF00;

	/** the screens the graph is checked on */
	private static final int[][] SCREENS = {{1080, 2340}, {2340, 1080}, {1024, 600}};

	private static final float[] DENSITIES = {2.75f, 2.75f, 1.5f};

	/** the windows of time the graph is checked with */
	private static final long[][] WINDOWS = {
		// the whole trip
		{0L, 119L * MINUTE},
		// four minutes
		{30L * MINUTE, 34L * MINUTE},
		// two hours, which is what his picture showed
		{0L, 120L * MINUTE},
		// zoomed in on one minute
		{58L * MINUTE, 59L * MINUTE},
	};

	private static TripSeries.Variable readings()
	{
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		// one reading every twenty seconds for two hours
		for (long t = 0L; t <= 120L * MINUTE; t += 20000L)
		{
			points.add(new TripSeries.Point(START + t, 40.0 + (t / 20000L) % 30));
		}
		return TripSeries.variable(0x0D, 0, "السرعة", "كم/س", points);
	}

	private static GraphPainter.Request request(long fromOffset, long toOffset, int width,
	                                            int height, float density)
	{
		GraphPainter.Request request = new GraphPainter.Request();
		request.tripStartMs = START;
		request.fromMs = START + fromOffset;
		request.toMs = START + toOffset;
		request.width = width;
		request.height = height;
		request.density = density;
		request.strips.add(new GraphPainter.Strip(readings(), "السرعة", "كم/س", CURVE));
		return request;
	}

	/** @return the x of every shape of one colour, both ends of a line */
	private static List<Float> xsOf(List<GraphPainter.Primitive> shapes, int color)
	{
		List<Float> found = new ArrayList<Float>();
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.color != color)
			{
				continue;
			}
			found.add(Float.valueOf(shape.x1));
			if (shape.kind == GraphPainter.LINE)
			{
				found.add(Float.valueOf(shape.x2));
			}
		}
		return found;
	}

	private static float nearest(List<Float> xs, float wanted)
	{
		float best = Float.MAX_VALUE;
		for (Float x : xs)
		{
			best = Math.min(best, Math.abs(x.floatValue() - wanted));
		}
		return best;
	}

	@Test
	public void aMarkItsReadingAndTheFingerAgreeOnEveryScreen()
	{
		for (int screen = 0; screen < SCREENS.length; screen++)
		{
			int width = SCREENS[screen][0];
			int height = SCREENS[screen][1];
			float density = DENSITIES[screen];
			for (long[] window : WINDOWS)
			{
				String where = width + "x" + height + " window " + window[0] / MINUTE
					+ ".." + window[1] / MINUTE + " min";
				GraphPainter.Request request = request(window[0], window[1], width, height,
					density);

				// a mark on a reading inside the window, and a finger on another one
				long markMs = START + window[0] + (window[1] - window[0]) / 3L;
				long touchMs = START + window[0] + (window[1] - window[0]) / 2L;
				request.marks.add(TripMark.manual(markMs));
				request.hasTouch = true;
				request.touchMs = touchMs;
				List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);

				float markX = GraphPainter.xOf(markMs, request);
				float touchX = GraphPainter.xOf(touchMs, request);
				float markOff = nearest(xsOf(shapes, GraphPainter.COLOR_MARK), markX);
				float touchOff = nearest(xsOf(shapes, GraphPainter.COLOR_TOUCH), touchX);
				assertTrue(where + ": the mark is where the time says, off by " + markOff,
					markOff <= 0.5f);
				assertTrue(where + ": the finger line is where the time says, off by "
					+ touchOff, touchOff <= 0.5f);

				// every reading which is on the screen is drawn where the same
				// function puts it, a column of a zoomed out trip included
				List<Float> curve = xsOf(shapes, CURVE);
				for (TripSeries.Point point : request.strips.get(0).variable.points)
				{
					if (point.tsMs < request.fromMs || point.tsMs > request.toMs)
					{
						continue;
					}
					float x = GraphPainter.xOf(point.tsMs, request);
					assertTrue(where + ": the reading at " + point.tsMs
							+ " is drawn at its own x, off by " + nearest(curve, x),
						nearest(curve, x) <= 1.5f);
				}

				// nothing is drawn under the scale numbers, and the tap reads back
				float right = GraphPainter.plotRight(request);
				assertTrue(where + ": the plot ends before the scale column",
					right <= width - GraphPainter.SCALE_DP * density + 0.5f);
				assertTrue(where + ": the mark is inside the plot", markX <= right + 0.5f);
				assertTrue(where + ": the finger line is inside the plot",
					touchX <= right + 0.5f);
				for (Float x : curve)
				{
					assertTrue(where + ": a curve shape is inside the plot, at " + x,
						x.floatValue() <= right + 0.5f);
					assertTrue(where + ": a curve shape is not left of the plot, at " + x,
						x.floatValue() >= GraphPainter.plotLeft(request) - 0.5f);
				}
				assertEquals(where + ": a tap reads back the moment under it", touchMs,
					GraphPainter.timeAt(touchX, request), 1L);
			}
		}
	}

	@Test
	public void theAxisAndTheMarksUseTheSameColumn()
	{
		// the case in his picture: a mark at 110 minutes of a two hour trip
		GraphPainter.Request request = request(0L, 120L * MINUTE, 1080, 2340, 2.75f);
		long markMs = START + 110L * MINUTE;
		request.marks.add(TripMark.manual(markMs));
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);

		float wanted = GraphPainter.xOf(markMs, request);
		float markOff = nearest(xsOf(shapes, GraphPainter.COLOR_MARK), wanted);
		float readingOff = nearest(xsOf(shapes, CURVE), wanted);
		assertTrue("the mark is at the moment, off by " + markOff, markOff <= 0.5f);
		assertTrue("and the curve is there too, off by " + readingOff,
			readingOff <= 1.5f);
		// the reading is drawn inside the plot, not on the scale numbers
		for (Float x : xsOf(shapes, CURVE))
		{
			assertTrue("a curve shape is left of the scale column, at " + x,
				x.floatValue() <= GraphPainter.plotRight(request) + 0.5f);
		}
	}
}
