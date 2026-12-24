/*
 * Yaris Monitor - the trip graph, drawn as shapes so it can be checked
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a trip's readings into the shapes the graph is made of.
 * <p>
 * The work is done here, in plain Java, and not in the view: the same shapes are
 * drawn on the phone and checked by a test, so what is on the screen can be
 * judged without one. Each variable gets its own strip with its own scale and
 * unit on one shared time axis, the time runs from left to right, and the marks
 * and the touched moment are lines across every strip.
 * <p>
 * Zoomed out, a strip is drawn from the smallest and the largest reading of each
 * column, so a drop of a single sample never disappears. Zoomed in, the line is
 * broken wherever the readings are further apart than that variable's own limit,
 * so a disconnection is never drawn as a line.
 */
public final class GraphPainter
{
	/** a line of the graph */
	public static final int LINE = 0;
	/** a filled rectangle, for the background of a strip or a mark */
	public static final int RECT = 1;
	/** a text, for a label, a scale or a time */
	public static final int TEXT = 2;

	/** how tall the time axis at the top is, in dp */
	public static final float AXIS_DP = 22f;
	/** how wide the scale at the right of a strip is, in dp */
	public static final float SCALE_DP = 44f;
	/** the smallest gap between a line and the edge of a strip, in dp */
	public static final float PAD_DP = 4f;

	/** one shape */
	public static final class Primitive
	{
		public final int kind;
		public final float x1;
		public final float y1;
		public final float x2;
		public final float y2;
		public final int color;
		public final float width;
		public final String text;
		public final float size;

		private Primitive(int kind, float x1, float y1, float x2, float y2, int color,
		                  float width, String text, float size)
		{
			this.kind = kind;
			this.x1 = x1;
			this.y1 = y1;
			this.x2 = x2;
			this.y2 = y2;
			this.color = color;
			this.width = width;
			this.text = text;
			this.size = size;
		}

		static Primitive line(float x1, float y1, float x2, float y2, int color, float width)
		{
			return new Primitive(LINE, x1, y1, x2, y2, color, width, null, 0f);
		}

		static Primitive rect(float x, float y, float w, float h, int color)
		{
			return new Primitive(RECT, x, y, x + w, y + h, color, 0f, null, 0f);
		}

		static Primitive text(float x, float y, String text, int color, float size)
		{
			return new Primitive(TEXT, x, y, 0f, 0f, color, 0f, text, size);
		}
	}

	/** one variable on its own strip */
	public static final class Strip
	{
		public final TripSeries.Variable variable;
		public final String label;
		public final String units;
		public final int color;

		public Strip(TripSeries.Variable variable, String label, String units, int color)
		{
			this.variable = variable;
			this.label = label;
			this.units = units;
			this.color = color;
		}
	}

	/** what to draw */
	public static final class Request
	{
		public final List<Strip> strips = new ArrayList<Strip>();
		public long fromMs;
		public long toMs;
		/** when the trip started, so the axis names the trip's own time */
		public long tripStartMs;
		public int width;
		public int height;
		public float density = 1f;
		/** the moment the finger is on, if any */
		public boolean hasTouch;
		public long touchMs;
		/** the marks of the trip */
		public final List<TripMark> marks = new ArrayList<TripMark>();
		/** true for a demo trip, which says so on the graph */
		public boolean demo;
		/** true when the trip is older than the raw data and only per minute rows exist */
		public boolean perMinute;
	}

	/** the colours of the dark cockpit style */
	public static final int COLOR_BACKGROUND = 0xFF0E1116;
	public static final int COLOR_GRID = 0x22FFFFFF;
	public static final int COLOR_TEXT = 0xFFE6E6E6;
	public static final int COLOR_DIM = 0xFF8A939E;
	public static final int COLOR_MARK = 0xFFFF5252;
	public static final int COLOR_TOUCH = 0xFFFFC107;
	public static final int COLOR_STRIP = 0x14FFFFFF;

	/** the colours of the strips, in order */
	private static final int[] STRIP_COLORS = {0xFF4FC3F7, 0xFFFFB74D, 0xFF81C784, 0xFFBA68C8,
		0xFFFF8A65, 0xFF4DD0E1};

	private GraphPainter()
	{
		// static use only
	}

	/**
	 * @param request what to draw
	 * @return the shapes, back to front
	 */
	public static List<Primitive> paint(Request request)
	{
		List<Primitive> shapes = new ArrayList<Primitive>();
		if (request == null || request.width <= 0 || request.height <= 0)
		{
			return shapes;
		}
		float density = request.density <= 0f ? 1f : request.density;
		float axis = AXIS_DP * density;
		float scale = SCALE_DP * density;
		float pad = PAD_DP * density;
		shapes.add(Primitive.rect(0f, 0f, request.width, request.height, COLOR_BACKGROUND));

		if (request.strips.isEmpty())
		{
			return shapes;
		}
		float stripHeight = (request.height - axis) / request.strips.size();
		for (int i = 0; i < request.strips.size(); i++)
		{
			Strip strip = request.strips.get(i);
			int color = strip.color != 0 ? strip.color : STRIP_COLORS[i % STRIP_COLORS.length];
			float top = axis + i * stripHeight;
			paintStrip(shapes, request, strip, color, top, stripHeight, scale, pad, density);
		}

		// the marks: one line across every strip
		for (TripMark mark : request.marks)
		{
			if (mark.tsMs < request.fromMs || mark.tsMs > request.toMs)
			{
				continue;
			}
			float x = xOf(mark.tsMs, request);
			shapes.add(Primitive.line(x, axis, x, request.height, COLOR_MARK, density));
		}

		// the moment the finger is on, and its time, exactly
		if (request.hasTouch)
		{
			float x = xOf(request.touchMs, request);
			shapes.add(Primitive.line(x, axis, x, request.height, COLOR_TOUCH, density));
			String time = GraphText.timeOfDay(request.touchMs);
			float textWidth = GraphText.widthOf(time, 11f * density);
			// inside the graph, under the axis, so it never sits on a tick label
			float textX = Math.max(0f, Math.min(request.width - textWidth, x + 4f * density));
			shapes.add(Primitive.rect(textX - 2f * density, axis + 1f * density,
				textWidth + 4f * density, 13f * density, COLOR_BACKGROUND));
			shapes.add(Primitive.text(textX, axis + 2f * density, time, COLOR_TOUCH,
				11f * density));
		}

		// the time axis
		paintAxis(shapes, request, axis, density);
		if (request.demo)
		{
			// at the far end of the axis, where the tick labels are not
			float demoWidth = GraphText.widthOf("DEMO", 10f * density);
			shapes.add(Primitive.text(request.width - demoWidth - 4f * density,
				axis - 6f * density, "DEMO", COLOR_DIM, 10f * density));
		}
		return shapes;
	}

	private static void paintStrip(List<Primitive> shapes, Request request, Strip strip,
	                               int color, float top, float height, float scale,
	                               float pad, float density)
	{
		float left = pad;
		float right = request.width - scale;
		float bottom = top + height - pad;
		float drawTop = top + pad;
		if (right <= left || bottom <= drawTop)
		{
			return;
		}
		shapes.add(Primitive.rect(left, top, right - left, height, COLOR_STRIP));
		// the label and the unit at the left, the scale at the right
		shapes.add(Primitive.text(left + 2f * density, top + 12f * density, strip.label,
			COLOR_TEXT, 12f * density));
		if (strip.units != null && strip.units.length() > 0)
		{
			shapes.add(Primitive.text(left + 2f * density, top + 24f * density, strip.units,
				COLOR_DIM, 10f * density));
		}

		TripSeries.Variable variable = strip.variable;
		if (variable == null || variable.points.isEmpty())
		{
			shapes.add(Primitive.text((left + right) / 2f, (top + bottom) / 2f, "--",
				COLOR_DIM, 14f * density));
			return;
		}
		double min = Double.MAX_VALUE;
		double max = -Double.MAX_VALUE;
		for (TripSeries.Point point : variable.points)
		{
			if (point.tsMs < request.fromMs || point.tsMs > request.toMs)
			{
				continue;
			}
			min = Math.min(min, point.value);
			max = Math.max(max, point.value);
		}
		if (min > max)
		{
			// no reading inside the window
			min = variable.points.get(0).value;
			max = min;
		}
		if (max - min < 1e-9)
		{
			// a flat line is drawn in the middle, with a little air around it
			double middle = (min + max) / 2.0;
			min = middle - Math.max(Math.abs(middle) * 0.05, 0.5);
			max = middle + Math.max(Math.abs(middle) * 0.05, 0.5);
		}
		shapes.add(Primitive.text(right + 2f * density, top + 12f * density,
			GraphText.number(max), COLOR_DIM, 10f * density));
		shapes.add(Primitive.text(right + 2f * density,
			bottom - 10f * density - 2f * density, GraphText.number(min),
			COLOR_DIM, 10f * density));

		double span = max - min;
		float plotWidth = right - left;
		boolean zoomedOut = (request.toMs - request.fromMs) / Math.max(1f, plotWidth)
			> Math.max(1L, variable.normalIntervalMs());

		if (zoomedOut)
		{
			// one column per pixel: the smallest and the largest reading of the column
			int columns = Math.max(1, (int) plotWidth);
			List<TripSeries.Bucket> buckets = variable.buckets(request.fromMs,
				request.toMs, columns);
			float previousX = Float.NaN;
			float previousMin = 0f;
			float previousMax = 0f;
			for (int i = 0; i < buckets.size(); i++)
			{
				TripSeries.Bucket bucket = buckets.get(i);
				if (bucket.empty)
				{
					previousX = Float.NaN;
					continue;
				}
				float x = left + i;
				float yMin = yOf(bucket.min, min, span, drawTop, bottom);
				float yMax = yOf(bucket.max, min, span, drawTop, bottom);
				if (yMax - yMin >= 1f)
				{
					shapes.add(Primitive.line(x, yMin, x, yMax, color, 1f * density));
				}
				else
				{
					shapes.add(Primitive.line(x, yMin, x, yMin + 1f, color, 1f * density));
				}
				if (!Float.isNaN(previousX))
				{
					// join the columns, from the middle of the one before
					float joinFrom = (previousMin + previousMax) / 2f;
					float joinTo = (yMin + yMax) / 2f;
					shapes.add(Primitive.line(previousX, joinFrom, x, joinTo, color,
						1f * density));
				}
				previousX = x;
				previousMin = yMin;
				previousMax = yMax;
			}
			return;
		}

		// zoomed in: the line itself, broken at every gap
		for (List<TripSeries.Point> stretch : variable.segments(request.fromMs, request.toMs))
		{
			float previousX = 0f;
			float previousY = 0f;
			boolean first = true;
			for (TripSeries.Point point : stretch)
			{
				float x = xOf(point.tsMs, request);
				float y = yOf(point.value, min, span, drawTop, bottom);
				if (!first)
				{
					shapes.add(Primitive.line(previousX, previousY, x, y, color,
						1.6f * density));
				}
				previousX = x;
				previousY = y;
				first = false;
			}
		}
	}

	private static void paintAxis(List<Primitive> shapes, Request request, float axis,
	                              float density)
	{
		shapes.add(Primitive.line(0f, axis, request.width, axis, COLOR_GRID, density));
		long span = request.toMs - request.fromMs;
		if (span <= 0L)
		{
			return;
		}
		// a tick every whole minute of a long window, every ten seconds of a short one
		long step = span > 20L * 60L * 1000L ? 10L * 60L * 1000L
			: span > 5L * 60L * 1000L ? 60L * 1000L : 10L * 1000L;
		long first = ((request.fromMs + step - 1L) / step) * step;
		for (long ts = first; ts <= request.toMs; ts += step)
		{
			float x = xOf(ts, request);
			shapes.add(Primitive.line(x, axis - 3f * density, x, axis, COLOR_GRID, density));
			long origin = (request.tripStartMs > 0L) ? request.tripStartMs : request.fromMs;
			String label = GraphText.offsetOf(ts - origin);
			float width = GraphText.widthOf(label, 9f * density);
			if (x - width / 2f > 0f && x + width / 2f < request.width)
			{
				shapes.add(Primitive.text(x - width / 2f, axis - 5f * density, label,
					COLOR_DIM, 9f * density));
			}
		}
	}

	/** @return where a moment is on the screen */
	public static float xOf(long tsMs, Request request)
	{
		long span = Math.max(1L, request.toMs - request.fromMs);
		double part = (double) (tsMs - request.fromMs) / span;
		return (float) (part * request.width);
	}

	/** @return where a value is inside a strip */
	private static float yOf(double value, double min, double span, float top, float bottom)
	{
		double part = (value - min) / span;
		if (part < 0.0)
		{
			part = 0.0;
		}
		if (part > 1.0)
		{
			part = 1.0;
		}
		return (float) (bottom - part * (bottom - top));
	}
}
