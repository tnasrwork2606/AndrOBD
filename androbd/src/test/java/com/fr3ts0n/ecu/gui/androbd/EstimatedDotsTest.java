package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * The estimated readings on the graph: a hollow dot, never a curve, and never the
 * scale. The throttle difference keeps the pairs that were read while the throttle
 * moved; those are marked as estimates and drawn as marks, so the line stops where
 * the readings stop and the driver sees why.
 */
public class EstimatedDotsTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long STEP = 1_000L;

	private static TripSeries.Variable throttle(boolean estimateInTheMiddle)
	{
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		for (int i = 0; i < 20; i++)
		{
			// a steady value, with one estimate far above it in the middle
			boolean estimated = estimateInTheMiddle && i == 10;
			points.add(new TripSeries.Point(START + i * STEP, estimated ? 9.9 : 0.85,
				estimated));
		}
		return TripSeries.variable(ThrottleSensorDifference.SYNTHETIC_PID, 0, "ΔTP", "V",
			points);
	}

	private static GraphPainter.Request request(TripSeries.Variable variable)
	{
		GraphPainter.Request request = new GraphPainter.Request();
		request.fromMs = START;
		request.toMs = START + 19 * STEP;
		request.width = 800;
		request.height = 400;
		request.density = 1f;
		request.estimatedText = "estimated, throttle moving";
		request.strips.add(new GraphPainter.Strip(variable, "ΔTP", "V", 0));
		return request;
	}

	private static List<GraphPainter.Primitive> of(List<GraphPainter.Primitive> shapes,
	                                               int kind)
	{
		List<GraphPainter.Primitive> result = new ArrayList<GraphPainter.Primitive>();
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.kind == kind)
			{
				result.add(shape);
			}
		}
		return result;
	}

	@Test
	public void anEstimateIsADotAndNotAPointOfTheLine()
	{
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request(throttle(true)));

		List<GraphPainter.Primitive> dots = of(shapes, GraphPainter.DOT);
		assertEquals("one dot for the one estimate", 1, dots.size());
		assertTrue("the dot is drawn hollow", dots.get(0).size > 0f);
		assertTrue("with a radius", dots.get(0).width > 0f);

		// the curve stops on either side of it: no stretch of the line reaches the dot
		float x = dots.get(0).x1;
		for (GraphPainter.Primitive line : of(shapes, GraphPainter.LINE))
		{
			if (line.width < 1.5f)
			{
				// the axis and the frame, not the curve
				continue;
			}
			assertFalse("no line joins the estimate",
				Math.abs(line.x1 - x) < 0.5f || Math.abs(line.x2 - x) < 0.5f);
		}
	}

	@Test
	public void theEstimateIsDrawnInALighterShadeThanTheCurve()
	{
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request(throttle(true)));
		int dot = of(shapes, GraphPainter.DOT).get(0).color;
		int curve = 0;
		for (GraphPainter.Primitive line : of(shapes, GraphPainter.LINE))
		{
			if (line.width >= 1.5f)
			{
				// the curve, not the axis
				curve = line.color;
				break;
			}
		}

		assertTrue("the curve was found", curve != 0);
		assertTrue("the dot is a shade of the curve, not the curve", dot != curve);
		assertTrue("lighter: nearer the background", brightness(dot) > brightness(curve));
	}

	@Test
	public void anEstimateNeverSetsTheScale()
	{
		List<GraphPainter.Primitive> plain = GraphPainter.paint(request(throttle(false)));
		List<GraphPainter.Primitive> withEstimate =
			GraphPainter.paint(request(throttle(true)));

		assertEquals("the scale is the readings' own, estimate or not",
			scaleText(plain), scaleText(withEstimate));
	}

	@Test
	public void theLegendOnlyShowsWhenThereIsAnEstimate()
	{
		assertTrue("the legend is on the strip with the estimate",
			hasText(GraphPainter.paint(request(throttle(true))),
				"estimated, throttle moving"));
		assertFalse("and not on a strip without one",
			hasText(GraphPainter.paint(request(throttle(false))),
				"estimated, throttle moving"));
	}

	@Test
	public void theColumnsOfAZoomedOutGraphTakeNoEstimate()
	{
		TripSeries.Variable variable = throttle(true);
		List<TripSeries.Bucket> buckets = variable.buckets(START, START + 19 * STEP, 20);
		double max = -Double.MAX_VALUE;
		for (TripSeries.Bucket bucket : buckets)
		{
			if (!bucket.empty)
			{
				max = Math.max(max, bucket.max);
			}
		}
		assertTrue("the estimate is not a column of readings", max < 1.0);
	}

	private static String scaleText(List<GraphPainter.Primitive> shapes)
	{
		// the largest and smallest of the scale, in its own column right of the plot
		StringBuilder text = new StringBuilder();
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.kind == GraphPainter.TEXT && shape.x1 > 700f)
			{
				text.append(shape.text).append('|');
			}
		}
		return text.toString();
	}

	private static boolean hasText(List<GraphPainter.Primitive> shapes, String wanted)
	{
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.kind == GraphPainter.TEXT && wanted.equals(shape.text))
			{
				return true;
			}
		}
		return false;
	}

	private static int brightness(int color)
	{
		int r = (color >> 16) & 0xFF;
		int g = (color >> 8) & 0xFF;
		int b = color & 0xFF;
		return r + g + b;
	}

	@Test
	public void theDemoLabelEndsInsideThePage()
	{
		GraphPainter.Request request = request(throttle(false));
		request.demo = true;
		request.demoText = "DEMO";
		// the width the font really takes: wider than the estimate, which is what let
		// the word run off the right edge
		request.demoWidth = 44f;

		GraphPainter.Primitive demo = null;
		for (GraphPainter.Primitive shape : GraphPainter.paint(request))
		{
			if (shape.kind == GraphPainter.TEXT && "DEMO".equals(shape.text))
			{
				demo = shape;
			}
		}
		assertTrue("the label is drawn", demo != null);
		assertTrue("and it ends inside the page, with a margin",
			demo.x1 + request.demoWidth <= request.width - 2f);
	}

	@Test
	public void theDemoLabelUsesTheMeasuredWidthWhenThereIsOne()
	{
		GraphPainter.Request narrow = request(throttle(false));
		narrow.demo = true;
		narrow.demoText = "DEMO";
		narrow.demoWidth = 0f;
		GraphPainter.Request wide = request(throttle(false));
		wide.demo = true;
		wide.demoText = "DEMO";
		wide.demoWidth = 44f;

		float narrowX = 0f;
		for (GraphPainter.Primitive shape : GraphPainter.paint(narrow))
		{
			if (shape.kind == GraphPainter.TEXT && "DEMO".equals(shape.text))
			{
				narrowX = shape.x1;
			}
		}
		float wideX = 0f;
		for (GraphPainter.Primitive shape : GraphPainter.paint(wide))
		{
			if (shape.kind == GraphPainter.TEXT && "DEMO".equals(shape.text))
			{
				wideX = shape.x1;
			}
		}
		assertTrue("the measured word starts further left than the estimated one",
			wideX < narrowX);
	}
}
