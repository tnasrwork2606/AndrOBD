package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * The graph as shapes: what the screen is made of is checked here, so the
 * picture can be judged without a phone.
 */
public class GraphPainterTest
{
	private static final long START = 1_700_000_000_000L;

	private static TripSeries.Variable speed(int count, long stepMs, long holeAt, long holeMs)
	{
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		long t = START;
		for (int i = 0; i < count; i++)
		{
			if (holeMs > 0 && t >= holeAt && t < holeAt + holeMs)
			{
				t += stepMs;
				continue;
			}
			points.add(new TripSeries.Point(t, 90.0));
			t += stepMs;
		}
		return TripSeries.variable(0x0D, 0, "السرعة", "كم/س", points);
	}

	private static GraphPainter.Request request(TripSeries.Variable variable, long toMs,
	                                            int width)
	{
		GraphPainter.Request request = new GraphPainter.Request();
		request.fromMs = START;
		request.toMs = toMs;
		request.width = width;
		request.height = 400;
		request.density = 1f;
		request.strips.add(new GraphPainter.Strip(variable, "السرعة", "كم/س", 0));
		return request;
	}

	private static int count(List<GraphPainter.Primitive> shapes, int kind)
	{
		int total = 0;
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.kind == kind)
			{
				total++;
			}
		}
		return total;
	}

	@Test
	public void aSingleLowReadingIsDrawnWhenTheWholeTripIsOnScreen()
	{
		TripSeries.Variable variable = speed(300, 200L, -1L, 0L);
		// one single reading far below the others
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>(variable.points);
		points.set(150, new TripSeries.Point(points.get(150).tsMs, 20.0));
		variable = TripSeries.variable(0x0D, 0, "السرعة", "كم/س", points);

		GraphPainter.Request request = request(variable, START + 60000L, 300);
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);

		boolean sawTheDrop = false;
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.kind == GraphPainter.LINE && Math.abs(shape.x2 - shape.x1) < 1.5f
				&& Math.abs(shape.y2 - shape.y1) > 20f)
			{
				// a column which is tall because it holds the drop and the rest
				sawTheDrop = true;
			}
		}
		assertTrue("the single low reading is a tall column when zoomed out", sawTheDrop);
	}

	@Test
	public void aDisconnectionIsNeverJoinedByALine()
	{
		// ten seconds without an answer
		TripSeries.Variable variable = speed(100, 200L, START + 8000L, 10000L);
		GraphPainter.Request request = request(variable, START + 20000L, 1000);
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);

		for (GraphPainter.Primitive shape : shapes)
		{
			boolean dataLine = shape.kind == GraphPainter.LINE
				&& shape.color != GraphPainter.COLOR_GRID
				&& shape.color != GraphPainter.COLOR_MARK
				&& shape.color != GraphPainter.COLOR_TOUCH
				&& shape.color != GraphPainter.COLOR_BACKGROUND;
			if (dataLine && Math.abs(shape.y2 - shape.y1) < 0.5f)
			{
				assertTrue("a line of " + Math.abs(shape.x2 - shape.x1) + " px crosses the gap",
					Math.abs(shape.x2 - shape.x1) < 200f);
			}
		}
	}

	@Test
	public void aMarkIsALineAcrossEveryStrip()
	{
		TripSeries.Variable variable = speed(50, 200L, -1L, 0L);
		GraphPainter.Request request = request(variable, START + 10000L, 500);
		request.marks.add(TripMark.manual(START + 5000L));
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);

		boolean found = false;
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.kind == GraphPainter.LINE && shape.color == GraphPainter.COLOR_MARK)
			{
				assertEquals("the mark is vertical", shape.x1, shape.x2, 0.01);
				assertTrue("the mark spans the strips", Math.abs(shape.y2 - shape.y1) > 300f);
				found = true;
			}
		}
		assertTrue("the mark is drawn", found);
	}

	@Test
	public void theTouchedMomentHasItsOwnLineAndItsTime()
	{
		TripSeries.Variable variable = speed(50, 200L, -1L, 0L);
		GraphPainter.Request request = request(variable, START + 10000L, 500);
		request.hasTouch = true;
		request.touchMs = START + 4000L;
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);

		boolean line = false;
		boolean time = false;
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.kind == GraphPainter.LINE && shape.color == GraphPainter.COLOR_TOUCH)
			{
				line = true;
			}
			if (shape.kind == GraphPainter.TEXT && shape.color == GraphPainter.COLOR_TOUCH)
			{
				time = shape.text.matches("\\d\\d:\\d\\d:\\d\\d");
			}
		}
		assertTrue("the touched moment is a line", line);
		assertTrue("the exact time is written next to it, with Western digits", time);
	}

	@Test
	public void aDemoTripSaysSoOnTheGraph()
	{
		TripSeries.Variable variable = speed(50, 200L, -1L, 0L);
		GraphPainter.Request request = request(variable, START + 10000L, 500);
		request.demo = true;
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
		boolean demo = false;
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.kind == GraphPainter.TEXT && "DEMO".equals(shape.text))
			{
				demo = true;
			}
		}
		assertTrue("the demo label is on the graph", demo);
	}

	@Test
	public void theGraphIsDrawnInTheDarkStyleWithItsStrips()
	{
		TripSeries.Variable first = speed(50, 200L, -1L, 0L);
		TripSeries.Variable second = speed(50, 200L, -1L, 0L);
		GraphPainter.Request request = request(first, START + 10000L, 500);
		request.strips.add(new GraphPainter.Strip(second, "دوران المحرك", "RPM", 0));
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);

		assertEquals("the background covers the screen", GraphPainter.COLOR_BACKGROUND,
			shapes.get(0).color);
		assertTrue("both strips are drawn", count(shapes, GraphPainter.RECT) >= 3);
		assertTrue("the time axis writes its ticks", count(shapes, GraphPainter.TEXT) >= 4);
	}

	/** a strip whose scale is set by real readings between 90 and 110 */
	private static TripSeries.Variable withEstimates(double estimatedValue)
	{
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		long t = START;
		for (int i = 0; i < 20; i++)
		{
			points.add(new TripSeries.Point(t, 90.0 + (i % 20)));
			t += 1000L;
		}
		points.add(new TripSeries.Point(START + 10500L, estimatedValue, true));
		return TripSeries.variable(0x0D, 0, "السرعة", "كم/س", points);
	}

	@Test
	public void anEstimatedDotBelowTheScaleIsNotDrawn()
	{
		/* His K7: an estimated dot outside the scale was drawn on the bottom edge and
		   read as a real 0.80 V. The scale here is 90 to 110, and the estimate is far
		   below it, so no dot may be drawn for it. */
		GraphPainter.Request request = request(withEstimates(0.8), START + 20000L, 800);
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
		assertEquals("no dot for a value the scale cannot show", 0,
			count(shapes, GraphPainter.DOT));
	}

	@Test
	public void anEstimatedDotInsideTheScaleIsDrawn()
	{
		GraphPainter.Request request = request(withEstimates(100.0), START + 20000L, 800);
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
		assertEquals("the estimate inside the scale is a dot", 1,
			count(shapes, GraphPainter.DOT));
	}
}
