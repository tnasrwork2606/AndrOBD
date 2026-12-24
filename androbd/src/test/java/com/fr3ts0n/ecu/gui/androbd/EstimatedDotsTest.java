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
			assertFalse("no line starts or ends at the estimate",
				Math.abs(line.x1 - x) < 0.5f || Math.abs(line.x2 - x) < 0.5f);
			assertFalse("and no line runs across it",
				Math.min(line.x1, line.x2) < x && Math.max(line.x1, line.x2) > x);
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

	/**
	 * Six strips with a mark and the finger on the page, at the phone size and at the
	 * car size, the last strip holding readings at the very top and the very bottom
	 * of its own range and estimates among them.
	 */
	private static GraphPainter.Request sixStrips(float density, int width, int height)
	{
		GraphPainter.Request request = new GraphPainter.Request();
		request.fromMs = START;
		request.toMs = START + 19 * STEP;
		request.width = width;
		request.height = height;
		request.density = density;
		request.estimatedText = "تقديري، الخانق متحرك";
		request.hasTouch = true;
		request.touchMs = START + 7 * STEP;
		request.marks.add(TripMark.manual(START + 4 * STEP));
		for (int i = 0; i < 5; i++)
		{
			request.strips.add(new GraphPainter.Strip(throttle(false), "السرعة " + i,
				"كم/س", 0));
		}
		// the last strip: every reading at one end or the other, estimates included
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		for (int i = 0; i < 20; i++)
		{
			boolean top = (i % 2) == 0;
			boolean estimated = (i % 5) == 0;
			points.add(new TripSeries.Point(START + i * STEP, top ? 9.9 : 0.1, estimated));
		}
		request.strips.add(new GraphPainter.Strip(TripSeries.variable(
			ThrottleSensorDifference.SYNTHETIC_PID, 0, "ΔTP", "V", points), "ΔTP", "V", 0));
		return request;
	}

	private static void nothingTouchesTheWords(String which, GraphPainter.Request request)
	{
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
		float stripHeight = (request.height - GraphPainter.AXIS_DP * request.density)
			/ request.strips.size();
		for (int i = 0; i < request.strips.size(); i++)
		{
			float top = GraphPainter.AXIS_DP * request.density + i * stripHeight;
			float words = top + GraphPainter.headerOf(request, request.strips.get(i),
				request.density);
			String where = which + ", strip " + i + " (words end at " + words + ")";

			for (GraphPainter.Primitive shape : shapes)
			{
				boolean inThisStrip = shape.y1 >= top - 0.01f
					&& shape.y1 < top + stripHeight;
				if (shape.kind == GraphPainter.DOT && inThisStrip)
				{
					assertTrue(where + ": a dot is under the words, at "
						+ (shape.y1 - shape.width),
						shape.y1 - shape.width >= words - 0.01f);
				}
				else if (shape.kind == GraphPainter.LINE && inThisStrip
					&& (shape.color == GraphPainter.COLOR_MARK
						|| shape.color == GraphPainter.COLOR_TOUCH))
				{
					// this strip's own piece of the mark
					assertTrue(where + ": a mark starts under the words, at " + shape.y1,
						shape.y1 >= words - 0.01f);
					assertTrue(where + ": and ends inside the strip, at " + shape.y2,
						shape.y2 <= top + stripHeight);
				}
				else if (shape.kind == GraphPainter.LINE && inThisStrip
					&& shape.width >= 1.5f
					&& shape.color != GraphPainter.COLOR_DIM
					&& shape.color != GraphPainter.COLOR_TEXT
					&& ((shape.color >>> 24) & 0xFF) >= 0x80)
				{
					// the curve of a strip, in its own colour (the faint lines of the
					// frame and the axis are left out)
					assertTrue(where + ": the curve is under the words, at "
							+ Math.min(shape.y1, shape.y2),
						Math.min(shape.y1, shape.y2) >= words - 0.01f);
				}
			}
			for (GraphPainter.Primitive shape : shapes)
			{
				if (shape.kind != GraphPainter.TEXT)
				{
					continue;
				}
				boolean name = shape.text.startsWith("السرعة") || shape.text.startsWith("ΔTP");
				boolean legend = shape.text.equals(request.estimatedText);
				if (!(name || legend) || shape.y1 < top || shape.y1 > words)
				{
					continue;
				}
				assertTrue(where + ": the words end above the plot, " + shape.text,
					shape.y1 <= words + 0.01f);

				// and nothing of the data may touch the word itself: the box of the
				// glyphs is the test, not the arithmetic of the band, so a page where
				// the band is too short for the words fails here as it fails on screen
				// the box of the glyphs as the phone's font really draws them: an
				// Arabic letter reaches well below its baseline, so the descent is
				// taken generously, not at a Latin quarter of the size
				float textTop = shape.y1 - 1.0f * shape.size;
				float textBottom = shape.y1 + 0.6f * shape.size;
				for (GraphPainter.Primitive mark : shapes)
				{
					if (mark.kind == GraphPainter.DOT)
					{
						float markTop = mark.y1 - mark.width;
						float markBottom = mark.y1 + mark.width;
						assertFalse(where + ": a dot covers the word " + shape.text,
							markBottom > textTop && markTop < textBottom);
					}
					else if (mark.kind == GraphPainter.LINE && mark.width >= 1.5f
						&& mark.color != GraphPainter.COLOR_DIM
						&& mark.color != GraphPainter.COLOR_TEXT
						&& ((mark.color >>> 24) & 0xFF) >= 0x80
						&& mark.color != GraphPainter.COLOR_MARK
						&& mark.color != GraphPainter.COLOR_TOUCH)
					{
						float markTop = Math.min(mark.y1, mark.y2);
						float markBottom = Math.max(mark.y1, mark.y2);
						assertFalse(where + ": the curve covers the word " + shape.text,
							markBottom > textTop && markTop < textBottom);
					}
				}
			}
		}
	}

	@Test
	public void noMarkTouchesTheWordsAtThePhoneSize()
	{
		nothingTouchesTheWords("phone", sixStrips(2.75f, 1080, 2340));
	}

	@Test
	public void noMarkTouchesTheWordsAtTheCarSize()
	{
		nothingTouchesTheWords("car", sixStrips(1.5f, 1024, 600));
	}

	@Test
	public void theLegendSharesTheNameLineWhenThereIsRoom()
	{
		GraphPainter.Request request = request(throttle(true));
		assertFalse("the two fit on one line",
			GraphPainter.legendOnSecondLine(request, request.strips.get(0), 1f));

		float titleY = 0f;
		float legendY = 0f;
		for (GraphPainter.Primitive shape : GraphPainter.paint(request))
		{
			if (shape.kind != GraphPainter.TEXT)
			{
				continue;
			}
			if (shape.text.equals(request.estimatedText))
			{
				legendY = shape.y1;
			}
			else if (shape.text.startsWith("ΔTP"))
			{
				titleY = shape.y1;
			}
		}
		assertEquals("the legend is on the name's own line", titleY, legendY, 0.01f);
	}

	@Test
	public void theLegendTakesASecondLineWhenTheStripIsNarrow()
	{
		GraphPainter.Request request = request(throttle(true));
		// a narrow page, and a name long enough that the legend cannot sit beside it
		request.width = 220;
		request.strips.clear();
		request.strips.add(new GraphPainter.Strip(throttle(true),
			"فرق حساسات الخانق بين الحساسين الأول والثاني", "V", 0));
		assertTrue("the two do not fit on one line",
			GraphPainter.legendOnSecondLine(request, request.strips.get(0), 1f));

		float titleY = 0f;
		float legendY = 0f;
		for (GraphPainter.Primitive shape : GraphPainter.paint(request))
		{
			if (shape.kind != GraphPainter.TEXT)
			{
				continue;
			}
			if (shape.text.equals(request.estimatedText))
			{
				legendY = shape.y1;
			}
			else if (shape.text.startsWith("فرق حساسات"))
			{
				titleY = shape.y1;
			}
		}
		assertTrue("the legend goes on the line under the name", legendY > titleY);
		float band = GraphPainter.headerOf(request, request.strips.get(0), 1f);
		float top = GraphPainter.AXIS_DP;
		assertTrue("the legend's baseline is inside the band",
			legendY <= top + band + 0.01f);
	}

	@Test
	public void anEstimateOutsideTheScaleIsDrawnAtTheEdgeOfThePlot()
	{
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		for (int i = 0; i < 20; i++)
		{
			// the readings stay low, and one estimate is far above them all
			points.add(new TripSeries.Point(START + i * STEP, i == 10 ? 5.0 : 0.85,
				i == 10));
		}
		GraphPainter.Request request = request(TripSeries.variable(
			ThrottleSensorDifference.SYNTHETIC_PID, 0, "ΔTP", "V", points));

		List<GraphPainter.Primitive> dots = new ArrayList<GraphPainter.Primitive>();
		for (GraphPainter.Primitive shape : GraphPainter.paint(request))
		{
			if (shape.kind == GraphPainter.DOT)
			{
				dots.add(shape);
			}
		}
		assertEquals(1, dots.size());
		float top = GraphPainter.AXIS_DP;
		float band = GraphPainter.headerOf(request, request.strips.get(0), 1f);
		float drawTop = top + band + GraphPainter.MARK_DP;
		assertEquals("the dot sits on the edge of the plot", drawTop, dots.get(0).y1, 0.01f);
		assertTrue("and never in the band of words",
			dots.get(0).y1 - dots.get(0).width >= top + band - 0.01f);
	}
}
