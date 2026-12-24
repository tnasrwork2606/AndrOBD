package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Item 11 of his review: the time labels of the axis have to have room for
 * their own text. The picture he was sent showed them running into each other,
 * because the step was chosen from a third of the plot instead of the distance
 * between two labels.
 */
public class GraphAxisLabelTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long MINUTE = 60000L;

	private static final int[][] SCREENS = {{1080, 2340}, {2340, 1080}, {1024, 600}};
	private static final float[] DENSITIES = {2.75f, 2.75f, 1.5f};

	/** four minutes, two hours and one minute of a trip */
	private static final long[] WINDOWS = {4L * MINUTE, 120L * MINUTE, MINUTE};

	private static GraphPainter.Request request(long windowMs, int width, int height,
	                                            float density)
	{
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		for (long t = 0L; t <= windowMs; t += 1000L)
		{
			points.add(new TripSeries.Point(START + t, 50.0));
		}
		GraphPainter.Request request = new GraphPainter.Request();
		request.tripStartMs = START;
		request.fromMs = START;
		request.toMs = START + windowMs;
		request.width = width;
		request.height = height;
		request.density = density;
		request.strips.add(new GraphPainter.Strip(
			TripSeries.variable(0x0D, 0, "السرعة", "كم/س", points), "السرعة", "كم/س",
			0xFF00FF00));
		return request;
	}

	@Test
	public void twoTimeLabelsNeverRunIntoEachOther()
	{
		for (int screen = 0; screen < SCREENS.length; screen++)
		{
			int width = SCREENS[screen][0];
			int height = SCREENS[screen][1];
			float density = DENSITIES[screen];
			for (long window : WINDOWS)
			{
				GraphPainter.Request request = request(window, width, height, density);
				String where = width + "x" + height + " window " + window / MINUTE + " min";

				// the labels of the axis are the times on the top line, above the line
				float axisY = GraphPainter.AXIS_DP * density;
				List<GraphPainter.Primitive> labels = new ArrayList<GraphPainter.Primitive>();
				for (GraphPainter.Primitive shape : GraphPainter.paint(request))
				{
					if (shape.kind == GraphPainter.TEXT
						&& shape.color == GraphPainter.COLOR_DIM
						&& shape.text.matches("\\d+:\\d\\d")
						&& shape.y1 < axisY)
					{
						labels.add(shape);
					}
				}
				assertTrue(where + ": the axis writes its labels", labels.size() >= 2);
				for (int i = 1; i < labels.size(); i++)
				{
					GraphPainter.Primitive left = labels.get(i - 1);
					GraphPainter.Primitive right = labels.get(i);
					float leftEnd = left.x1 + GraphText.widthOf(left.text, left.size);
					assertTrue(where + ": " + left.text + " and " + right.text
							+ " run into each other",
						right.x1 >= leftEnd);
				}
			}
		}
	}
}
