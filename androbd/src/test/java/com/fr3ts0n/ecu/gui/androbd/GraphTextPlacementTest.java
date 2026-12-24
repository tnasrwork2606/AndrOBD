package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the words of the graph are, as the painter places them.
 *
 * <p>A text shape carries the top of the word in y, the way a layout does, not its
 * baseline: a view which draws the baseline at y writes every word a third of its
 * height too low. The names of the strips used to reach into the curve and the
 * finger's time was written below the axis while its box was above it.</p>
 */
public class GraphTextPlacementTest
{
	private static final long START = 1_700_000_000_000L;
	private static final float DENSITY = 2f;

	private static TripSeries.Variable variable(String label, int count)
	{
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		for (int i = 0; i < count; i++)
		{
			points.add(new TripSeries.Point(START + i * 1000L, 40.0 + i));
		}
		return TripSeries.variable(0x0D, 0, label, "كم/س", points);
	}

	private static GraphPainter.Request request(String label, int count)
	{
		GraphPainter.Request request = new GraphPainter.Request();
		request.fromMs = START;
		request.toMs = START + count * 1000L;
		request.width = 540;
		request.height = 800;
		request.density = DENSITY;
		TripSeries.Variable variable = variable(label, count);
		// one worked-out reading, so the strip carries the legend of the hollow dots
		variable.points.add(new TripSeries.Point(START + 5000L, 41.0, true));
		request.strips.add(new GraphPainter.Strip(variable, label, "كم/س", 0xFF00AAFF));
		return request;
	}

	private static List<GraphPainter.Primitive> of(List<GraphPainter.Primitive> shapes,
	                                               int kind, int color)
	{
		List<GraphPainter.Primitive> found = new ArrayList<GraphPainter.Primitive>();
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.kind == kind && shape.color == color)
			{
				found.add(shape);
			}
		}
		return found;
	}

	@Test
	public void everyTextIsInsideTheBandAboveItsCurve()
	{
		GraphPainter.Request request = request("السرعة", 30);
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
		float axis = GraphPainter.AXIS_DP * DENSITY;
		List<GraphPainter.Primitive> texts = of(shapes, GraphPainter.TEXT, GraphPainter.COLOR_TEXT);
		assertTrue("the strip's name is drawn", texts.size() >= 1);
		for (GraphPainter.Primitive text : texts)
		{
			assertTrue("the name is below the axis row: " + text.text, text.y1 >= axis);
			assertTrue("the whole name is inside the band above the curve: " + text.text
					+ " y=" + text.y1 + " size=" + text.size,
				text.y1 + text.size <= axis + GraphPainter.HEADER_DP * DENSITY);
		}
	}

	@Test
	public void theSecondLineLegendStaysInsideItsOwnBand()
	{
		// a long name leaves no room beside it, so the legend takes the second line
		GraphPainter.Request request = request("فرق حساسات الخانق مع الوحدة", 30);
		request.estimatedText = "تقديري، الخانق متحرك";
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
		float top = GraphPainter.AXIS_DP * DENSITY;
		float band = GraphPainter.headerOf(request, request.strips.get(0), DENSITY);
		GraphPainter.Primitive legend = null;
		for (GraphPainter.Primitive shape : of(shapes, GraphPainter.TEXT,
			GraphPainter.COLOR_DIM))
		{
			if (request.estimatedText.equals(shape.text))
			{
				legend = shape;
			}
		}
		assertNotNull("the legend is drawn", legend);
		assertEquals("the legend took the second line", request.estimatedText, legend.text);
		assertTrue("the legend starts below the name's line: y=" + legend.y1,
			legend.y1 >= top + GraphPainter.HEADER_DP * DENSITY - 1f);
		assertTrue("the legend's words end inside the band, not in the plot: y="
				+ legend.y1 + " size=" + legend.size + " band=" + band,
			legend.y1 + legend.size <= top + band);
	}

	@Test
	public void theFingersTimeIsWrittenInsideItsOwnBoxAboveTheAxis()
	{
		GraphPainter.Request request = request("السرعة", 30);
		request.hasTouch = true;
		request.touchMs = START + 12_000L;
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
		float axis = GraphPainter.AXIS_DP * DENSITY;
		List<GraphPainter.Primitive> times =
			of(shapes, GraphPainter.TEXT, GraphPainter.COLOR_TOUCH);
		assertEquals("one time for the finger", 1, times.size());
		GraphPainter.Primitive time = times.get(0);
		GraphPainter.Primitive box = null;
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.kind == GraphPainter.RECT && shape.color == GraphPainter.COLOR_BACKGROUND
				&& shape.x1 <= time.x1 && shape.x2 >= time.x1
				&& shape.y2 <= axis + 0.01f)
			{
				box = shape;
			}
		}
		assertNotNull("the time has a box above the axis", box);
		assertTrue("the box is above the axis: bottom=" + box.y2, box.y2 <= axis);
		assertTrue("the words start inside the box: text y=" + time.y1 + " box top=" + box.y1,
			time.y1 >= box.y1);
		assertTrue("the words end inside the box: text bottom=" + (time.y1 + time.size)
				+ " box bottom=" + box.y2,
			time.y1 + time.size <= box.y2);
	}

	@Test
	public void theFingersTimeIsHiddenWhenItsMomentIsOutsideTheWindow()
	{
		GraphPainter.Request request = request("السرعة", 30);
		request.hasTouch = true;
		request.touchMs = request.toMs + 60_000L;
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
		assertEquals("no time for a moment which is not on this drawing", 0,
			of(shapes, GraphPainter.TEXT, GraphPainter.COLOR_TOUCH).size());
		assertEquals("and no line for it either", 0,
			of(shapes, GraphPainter.LINE, GraphPainter.COLOR_TOUCH).size());
	}

	@Test
	public void thePlaceOfTheCurvesIsInsideTheDrawing()
	{
		GraphPainter.Request request = request("السرعة", 30);
		float[] plot = GraphPainter.plotBounds(request, DENSITY);
		assertEquals("the curves start after the left padding", GraphPainter.PAD_DP * DENSITY,
			plot[0], 0.01f);
		assertEquals("the curves start under the axis row", GraphPainter.AXIS_DP * DENSITY,
			plot[1], 0.01f);
		assertEquals("and stop before the scale",
			request.width - GraphPainter.SCALE_DP * DENSITY, plot[2], 0.01f);
		assertEquals("down to the bottom of the drawing", request.height, plot[3], 0.01f);
	}

	@Test
	public void theFingersTimeNeverCoversATickLabel()
	{
		// the four sizes he reads the graph at, with the finger at the start, in the
		// middle and at the end of the trip
		int[][] sizes = {{1080, 2340}, {2340, 1080}, {1024, 600}, {1280, 720}};
		float[] densities = {2.75f, 2.75f, 1.5f, 1.5f};
		for (int s = 0; s < sizes.length; s++)
		{
			for (int position = 0; position < 3; position++)
			{
				GraphPainter.Request request = request("السرعة", 60);
				request.width = sizes[s][0];
				request.height = sizes[s][1];
				request.density = densities[s];
				request.hasTouch = true;
				request.touchMs = position == 0 ? request.fromMs + 1000L
					: position == 1 ? (request.fromMs + request.toMs) / 2L
					: request.toMs - 1000L;
				List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
				List<GraphPainter.Primitive> times =
					of(shapes, GraphPainter.TEXT, GraphPainter.COLOR_TOUCH);
				assertEquals("the time is drawn at " + sizes[s][0] + "x" + sizes[s][1],
					1, times.size());
				GraphPainter.Primitive time = times.get(0);
				float axis = GraphPainter.AXIS_DP * densities[s];
				// the box the time is written in: its right and left edges are what a
				// tick label may not reach
				GraphPainter.Primitive box = null;
				for (GraphPainter.Primitive shape : of(shapes, GraphPainter.RECT,
					GraphPainter.COLOR_BACKGROUND))
				{
					if (shape.y2 <= axis + 0.01f && shape.y1 <= time.y1
						&& shape.x1 <= time.x1 && shape.x2 >= time.x1)
					{
						box = shape;
					}
				}
				assertNotNull("the time has its box", box);
				assertTrue("the box stays on the plot: " + box.x1 + ".." + box.x2,
					box.x1 >= GraphPainter.PAD_DP * densities[s] - 0.01f
						&& box.x2 <= sizes[s][0] - GraphPainter.SCALE_DP * densities[s]
							+ 0.01f);
				for (GraphPainter.Primitive shape : of(shapes, GraphPainter.TEXT,
					GraphPainter.COLOR_DIM))
				{
					float labelTop = axis - 13f * densities[s];
					if (Math.abs(shape.y1 - labelTop) > 0.5f)
					{
						continue;
					}
					float margin = 2f * densities[s];
					boolean overlapsX = shape.x1 < box.x2 + margin
						&& shape.x1 + GraphText.widthOf(shape.text, shape.size)
							> box.x1 - margin;
					assertTrue("the tick label " + shape.text + " is not drawn where the"
							+ " finger's time is (" + sizes[s][0] + "x" + sizes[s][1]
							+ ", finger " + position + ")",
						!overlapsX);
				}
			}
		}
	}
}
