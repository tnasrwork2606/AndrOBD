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
 * judged without one.
 * <p>
 * One plot area is worked out once, and every moment goes through the same
 * time-to-x function: the curves, the marks, the touched moment, the time axis
 * and a tap on the screen. That is why a mark always sits on the reading it
 * belongs to, whatever the phone and whatever the zoom.
 * <p>
 * Zoomed out, a strip is drawn from the smallest and the largest reading of each
 * column, so a drop of a single sample never disappears. Zoomed in, the line is
 * broken wherever the readings are further apart than that variable's own limit,
 * so a disconnection is never drawn as a line. A trip which only has one row per
 * minute is drawn as a band from the smallest to the largest value of the minute.
 */
public final class GraphPainter
{
	/** a line of the graph */
	public static final int LINE = 0;
	/** a filled rectangle, for the background of a strip or a mark */
	public static final int RECT = 1;
	/** a text, for a label, a scale or a time */
	public static final int TEXT = 2;
	/** a hollow dot: an estimated reading, which is a mark and not a curve */
	public static final int DOT = 3;

	/** how tall the time axis at the top is, in dp */
	public static final float AXIS_DP = 22f;
	/** how wide the scale at the right of a strip is, in dp */
	public static final float SCALE_DP = 46f;
	/** the smallest gap between a line and the edge of a strip, in dp */
	public static final float PAD_DP = 4f;
	/**
	 * the line above each curve which carries the name and the unit, in dp: the
	 * height of the words themselves, their descent, and the room the marks need
	 */
	public static final float HEADER_DP = 20f;
	/** where the name of a strip starts, from the top of its band, in dp */
	public static final float NAME_DP = 7f;

	/** the line below the name which carries the legend of the estimated dots, in dp */
	public static final float LEGEND_DP = 14f;
	/**
	 * the room a mark of the curve needs on either side of the plot, in dp: the dot
	 * of an estimate has a radius, and half the width of the line reaches past the
	 * value it draws, so neither may touch the words above the curve
	 */
	public static final float MARK_DP = 4f;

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

		static Primitive dot(float x, float y, float radius, int color, float stroke)
		{
			return new Primitive(DOT, x, y, 0f, 0f, color, radius, null, stroke);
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
		/** the legend of the estimated dots, empty when they need no name */
		public String estimatedText;
		/** the moment the finger is on, if any */
		public boolean hasTouch;
		public long touchMs;
		/** the marks of the trip */
		public final List<TripMark> marks = new ArrayList<TripMark>();
		/** true for a demo trip, which says so on the graph */
		public boolean demo;
		/** the word the graph writes for a demo trip */
		public String demoText;
		/**
		 * the width of that word in pixels, measured with the font that draws it.
		 * GraphText only estimates a width, and an estimate that comes out narrow
		 * lets the word run off the right edge of the page: the screen measures it
		 * with its own paint and hands the width over.
		 */
		public float demoWidth;
		/** true when the trip is older than the raw data and only per minute rows exist */
		public boolean perMinute;
		/** the words the graph writes, so the screen follows the phone language */
		public String perMinuteText = "";
	}

	/** the colours of the dark cockpit style */
	public static final int COLOR_BACKGROUND = 0xFF0E1116;
	public static final int COLOR_GRID = 0x22FFFFFF;
	public static final int COLOR_TEXT = 0xFFE6E6E6;
	public static final int COLOR_DIM = 0xFF8A939E;
	public static final int COLOR_MARK = 0xFFFF5252;
	public static final int COLOR_TOUCH = 0xFFFFC107;
	public static final int COLOR_STRIP = 0x14FFFFFF;
	public static final int COLOR_BAND = 0x66FFFFFF;

	/** the colours of the strips, in order */
	private static final int[] STRIP_COLORS = {0xFF4FC3F7, 0xFFFFB74D, 0xFF81C784, 0xFFBA68C8,
		0xFFFF8A65, 0xFF4DD0E1};

	/** the steps a time axis may take, in ms */
	private static final long[] AXIS_STEPS = {10000L, 15000L, 30000L, 60000L, 120000L,
		300000L, 600000L, 900000L, 1800000L, 3600000L};

	/** the plot area of one drawing */
	private static final class Plot
	{
		float left;
		float right;
		float axis;
		float bottom;

		float width()
		{
			return right - left;
		}
	}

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
		shapes.add(Primitive.rect(0f, 0f, request.width, request.height, COLOR_BACKGROUND));

		Plot plot = plotOf(request, density);
		if (request.strips.isEmpty() || plot.width() <= 1f)
		{
			return shapes;
		}
		float stripHeight = (request.height - plot.axis) / request.strips.size();
		for (int i = 0; i < request.strips.size(); i++)
		{
			Strip strip = request.strips.get(i);
			int color = strip.color != 0 ? strip.color : STRIP_COLORS[i % STRIP_COLORS.length];
			float top = plot.axis + i * stripHeight;
			paintStrip(shapes, request, plot, strip, color, top, stripHeight, density);
		}
		if (request.perMinute && request.perMinuteText != null
			&& request.perMinuteText.length() > 0)
		{
			// the graph says it is only one row per minute
			float size = 10f * density;
			float textWidth = GraphText.widthOf(request.perMinuteText, size);
			shapes.add(Primitive.text(plot.right - textWidth - 2f * density,
				plot.axis + 2f * density, request.perMinuteText, COLOR_DIM, size));
		}

		// the marks: one line across every strip, on the same x as its reading, broken
		// where a strip writes its name and legend
		for (TripMark mark : request.marks)
		{
			if (mark.tsMs < request.fromMs || mark.tsMs > request.toMs)
			{
				continue;
			}
			float x = xOf(mark.tsMs, request, plot);
			for (int i = 0; i < request.strips.size(); i++)
			{
				float top = plot.axis + i * stripHeight;
				float words = headerOf(request, request.strips.get(i), density);
				shapes.add(Primitive.line(x, top + words, x,
					top + stripHeight - PAD_DP * density, COLOR_MARK, density));
			}
		}

		// the axis shares the row above the strips with the finger's time: a label
		// which the time would cover is not drawn at all, so no half word is left
		// sticking out on either side of it
		float[] timeBox = timeBoxOf(request, plot, density);
		paintAxis(shapes, request, plot, density, timeBox);

		// the moment the finger is on, and its time, exactly. A moment which is not
		// in the window has no line and no time: it is not on this drawing
		if (request.hasTouch && request.touchMs >= request.fromMs && request.touchMs <= request.toMs)
		{
			float x = xOf(request.touchMs, request, plot);
			for (int i = 0; i < request.strips.size(); i++)
			{
				float top = plot.axis + i * stripHeight;
				float words = headerOf(request, request.strips.get(i), density);
				shapes.add(Primitive.line(x, top + words, x,
					top + stripHeight - PAD_DP * density, COLOR_TOUCH, density));
			}
			String time = GraphText.timeOfDay(request.touchMs);
			float size = 11f * density;
			// the time goes in the axis row above the strips, never in a strip's band
			// of words: it used to be drawn inside the first strip and covered its name
			shapes.add(Primitive.rect(timeBox[0], timeBox[1], timeBox[2] - timeBox[0],
				timeBox[3] - timeBox[1], COLOR_BACKGROUND));
			// the time is written inside its own box, above the axis: the box is the
			// place of the words, and the text used to be drawn below the axis instead
			shapes.add(Primitive.text(timeBox[0] + 2f * density,
				plot.axis - size - 1.5f * density, time, COLOR_TOUCH, size));
		}

		return shapes;
	}

	/**
	 * The place of the readings on the drawing, so a view can keep the curves inside
	 * it: left, top, right, bottom.
	 *
	 * @param request what to draw
	 * @param density the screen density
	 * @return the plot rectangle
	 */
	public static float[] plotBounds(Request request, float density)
	{
		Plot plot = plotOf(request, density);
		return new float[]{plot.left, plot.axis, plot.right, request.height};
	}

	/** the one plot area every shape of this drawing uses */
	private static Plot plotOf(Request request, float density)
	{
		Plot plot = new Plot();
		plot.left = PAD_DP * density;
		plot.right = request.width - SCALE_DP * density;
		plot.axis = AXIS_DP * density;
		plot.bottom = request.height - PAD_DP * density;
		return plot;
	}

	private static void paintStrip(List<Primitive> shapes, Request request, Plot plot,
	                               Strip strip, int color, float top, float height,
	                               float density)
	{
		// the words sit in a band of their own, and the plot starts below it with
		// room for the marks: no dot and no line may reach the name or the legend
		boolean legend = hasLegend(request, strip);
		boolean secondLine = legendOnSecondLine(request, strip, density);
		float header = headerOf(request, strip, density);
		float drawTop = top + header + MARK_DP * density;
		float bottom = top + height - PAD_DP * density - MARK_DP * density;
		if (plot.right <= plot.left || bottom <= drawTop)
		{
			return;
		}
		shapes.add(Primitive.rect(plot.left, top, plot.width(), height, COLOR_STRIP));

		// the name and the unit on their own line, above the curve
		String label = labelOf(strip);
		// the baseline sits one line height below the top of the strip, so the whole
		// word is inside the band instead of reaching up into the axis row
		shapes.add(Primitive.text(plot.left + 2f * density, top + NAME_DP * density,
			label, COLOR_TEXT, 10f * density));

		TripSeries.Variable variable = strip.variable;
		if (variable == null || variable.points.isEmpty())
		{
			shapes.add(Primitive.text((plot.left + plot.right) / 2f,
				(drawTop + bottom) / 2f, "--", COLOR_DIM, 14f * density));
			return;
		}
		if (legend)
		{
			// what the hollow dots are: at the other end of the name's line, or on a
			// second line inside the band when the two do not fit side by side
			float size = 9f * density;
			float width = GraphText.widthOf(request.estimatedText, size);
			// the second line stays inside the band its own height reserves: it used to
			// be placed 9 dp below the first line's row and reach into the curve's plot
			float y = secondLine ? top + HEADER_DP * density + 1f * density
				: top + NAME_DP * density;
			shapes.add(Primitive.text(Math.max(plot.left + 2f * density,
				plot.right - width - 2f * density), y, request.estimatedText, COLOR_DIM,
				size));
		}
		double min = Double.MAX_VALUE;
		double max = -Double.MAX_VALUE;
		for (TripSeries.Point point : variable.points)
		{
			if (point.tsMs < request.fromMs || point.tsMs > request.toMs)
			{
				continue;
			}
			if (point.estimated)
			{
				// an estimate never sets the scale: it is a mark on the graph, not a
				// reading of the car
				continue;
			}
			min = Math.min(min, point.value);
			max = Math.max(max, point.value);
		}
		for (TripSeries.Band band : variable.bands)
		{
			if (band.tsMs < request.fromMs || band.tsMs > request.toMs)
			{
				continue;
			}
			min = Math.min(min, band.min);
			max = Math.max(max, band.max);
		}
		if (min > max)
		{
			// nothing but estimates in this window: they still have to be somewhere
			// the eye can see, so the scale comes from them
			for (TripSeries.Point point : variable.points)
			{
				if (point.tsMs < request.fromMs || point.tsMs > request.toMs)
				{
					continue;
				}
				min = Math.min(min, point.value);
				max = Math.max(max, point.value);
			}
		}
		if (min > max)
		{
			min = variable.points.get(0).value;
			max = min;
		}
		if (max - min < 1e-9)
		{
			double middle = (min + max) / 2.0;
			min = middle - Math.max(Math.abs(middle) * 0.05, 0.5);
			max = middle + Math.max(Math.abs(middle) * 0.05, 0.5);
		}
		// the scale, in its own column to the right of the plot
		shapes.add(Primitive.text(plot.right + 3f * density, drawTop,
			GraphText.number(max), COLOR_DIM, 9f * density));
		shapes.add(Primitive.text(plot.right + 3f * density, bottom - 11f * density,
			GraphText.number(min), COLOR_DIM, 9f * density));

		double span = max - min;
		if (variable.isPerMinute())
		{
			// the minutes which have no raw readings: the smallest and largest of
			// each minute, with the average on top
			paintBand(shapes, request, plot, variable, color, drawTop, bottom, min, span,
				density);
		}
		if (!variable.hasRawReadings())
		{
			// the averages are already drawn as the band
			return;
		}
		float plotWidth = plot.width();
		boolean zoomedOut = (request.toMs - request.fromMs) / Math.max(1f, plotWidth)
			> Math.max(1L, variable.normalIntervalMs());
		if (zoomedOut)
		{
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
				float x = plot.left + i;
				float yMin = yOf(bucket.min, min, span, drawTop, bottom);
				float yMax = yOf(bucket.max, min, span, drawTop, bottom);
				shapes.add(Primitive.line(x, yMin, x, Math.max(yMin + 1f, yMax), color,
					density));
				if (!Float.isNaN(previousX))
				{
					shapes.add(Primitive.line(previousX, (previousMin + previousMax) / 2f,
						x, (yMin + yMax) / 2f, color, density));
				}
				previousX = x;
				previousMin = yMin;
				previousMax = yMax;
			}
			return;
		}
		paintEstimated(shapes, request, plot, variable, color, drawTop, bottom, min, span,
			density);
		// zoomed in: the line itself, broken at every gap
		for (List<TripSeries.Point> stretch : variable.segments(request.fromMs, request.toMs))
		{
			float previousX = 0f;
			float previousY = 0f;
			boolean first = true;
			for (TripSeries.Point point : stretch)
			{
				float x = xOf(point.tsMs, request, plot);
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
			/* His K7: with the join capped at fifteen seconds a slow reading stands
			   alone in its stretch, and a reading on its own is still a reading: it
			   is drawn as a dot instead of disappearing from the graph. */
			if (stretch.size() == 1)
			{
				TripSeries.Point only = stretch.get(0);
				shapes.add(Primitive.dot(xOf(only.tsMs, request, plot),
					yOf(only.value, min, span, drawTop, bottom), 2.0f * density, color,
					1.2f * density));
			}
		}
	}

	/** true when this strip writes the legend of the estimated dots */
	static boolean hasLegend(Request request, Strip strip)
	{
		return request.estimatedText != null && request.estimatedText.length() > 0
			&& strip.variable != null && hasEstimated(strip.variable, request);
	}

	/**
	 * The height of the band of words at the top of a strip, above its plot. The
	 * band holds the name, and the legend goes at the other end of that same line;
	 * only when the two do not fit side by side does the legend take a second line
	 * inside the band.
	 */
	static float headerOf(Request request, Strip strip, float density)
	{
		return HEADER_DP * density
			+ (legendOnSecondLine(request, strip, density) ? LEGEND_DP * density : 0f);
	}

	/** the words of a strip's name, with its unit */
	static String labelOf(Strip strip)
	{
		String label = strip.label == null ? "" : strip.label;
		if (strip.units != null && strip.units.length() > 0)
		{
			label = label + "  " + strip.units;
		}
		return label;
	}

	/** true when the name and the legend are too wide to share the strip's top line */
	static boolean legendOnSecondLine(Request request, Strip strip, float density)
	{
		if (!hasLegend(request, strip))
		{
			return false;
		}
		float plotWidth = request.width - (PAD_DP + SCALE_DP) * density;
		float titleWidth = GraphText.widthOf(labelOf(strip), 10f * density);
		float legendWidth = GraphText.widthOf(request.estimatedText, 9f * density);
		return titleWidth + legendWidth + 6f * density > plotWidth;
	}

	/** true when this variable has an estimate inside the window */
	static boolean hasEstimated(TripSeries.Variable variable, Request request)
	{
		for (TripSeries.Point point : variable.points)
		{
			if (point.estimated && point.tsMs >= request.fromMs && point.tsMs <= request.toMs)
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * The estimated readings: a hollow dot in a lighter shade of the curve's colour,
	 * never joined to the curve, because the line between two readings is a claim the
	 * estimate cannot make.
	 */
	private static void paintEstimated(List<Primitive> shapes, Request request, Plot plot,
	                                   TripSeries.Variable variable, int color, float drawTop,
	                                   float bottom, double min, double span, float density)
	{
		int lighter = lighter(color);
		for (TripSeries.Point point : variable.points)
		{
			if (!point.estimated || point.tsMs < request.fromMs || point.tsMs > request.toMs)
			{
				continue;
			}
			/* His K7: a dot whose value is outside the scale was drawn on the bottom
			   edge and read as a real reading there (his 0.80 V). A value the scale
			   cannot show is not drawn at all. */
			if (point.value < min || point.value > min + span)
			{
				continue;
			}
			float x = xOf(point.tsMs, request, plot);
			float y = yOf(point.value, min, span, drawTop, bottom);
			shapes.add(Primitive.dot(x, y, 2.6f * density, lighter, 1.2f * density));
		}
	}

	/** a shade of a colour, lighter, for the marks which are not readings */
	static int lighter(int color)
	{
		int a = (color >>> 24) & 0xFF;
		int r = (color >> 16) & 0xFF;
		int g = (color >> 8) & 0xFF;
		int b = color & 0xFF;
		// towards the strip background, not towards white: the page is dark
		int bg = COLOR_STRIP;
		int br = (bg >> 16) & 0xFF;
		int bgc = (bg >> 8) & 0xFF;
		int bb = bg & 0xFF;
		r = (r + br) / 2;
		g = (g + bgc) / 2;
		b = (b + bb) / 2;
		return (a << 24) | (r << 16) | (g << 8) | b;
	}

	/** the smallest and largest value of every minute, with the average on top */
	private static void paintBand(List<Primitive> shapes, Request request, Plot plot,
	                              TripSeries.Variable variable, int color, float drawTop,
	                              float bottom, double min, double span, float density)
	{
		float previousX = Float.NaN;
		float previousAvg = 0f;
		for (TripSeries.Band band : variable.bands)
		{
			if (band.tsMs < request.fromMs || band.tsMs > request.toMs)
			{
				previousX = Float.NaN;
				continue;
			}
			float x = xOf(band.tsMs, request, plot);
			float yMin = yOf(band.min, min, span, drawTop, bottom);
			float yMax = yOf(band.max, min, span, drawTop, bottom);
			float yAvg = yOf(band.avg, min, span, drawTop, bottom);
			// the band of the minute, as wide as one minute is on the screen
			float half = Math.max(1f, xOf(band.tsMs + 60000L, request, plot) - x);
			shapes.add(Primitive.rect(x - half / 2f, yMax, half, Math.max(1f, yMin - yMax),
				COLOR_BAND));
			shapes.add(Primitive.line(x, yMin, x, Math.max(yMin + 1f, yMax), color,
				density));
			if (!Float.isNaN(previousX))
			{
				shapes.add(Primitive.line(previousX, previousAvg, x, yAvg, color, density));
			}
			previousX = x;
			previousAvg = yAvg;
		}
	}

	/**
	 * The box of the finger's time in the axis row: left, top, right, bottom, or
	 * null when no time is drawn. The axis keeps its labels out of it.
	 *
	 * @param request what to draw
	 * @param plot    the place of the readings
	 * @param density the screen density
	 * @return the box, or null
	 */
	private static float[] timeBoxOf(Request request, Plot plot, float density)
	{
		if (!request.hasTouch || request.touchMs < request.fromMs
			|| request.touchMs > request.toMs)
		{
			return null;
		}
		float size = 11f * density;
		String time = GraphText.timeOfDay(request.touchMs);
		float textWidth = GraphText.widthOf(time, size);
		float x = xOf(request.touchMs, request, plot);
		// the whole box stays on the plot, so it never reaches into the scale column
		float pad = 2f * density;
		float textX = Math.max(plot.left + pad, Math.min(plot.right - textWidth - pad,
			x + 4f * density));
		return new float[]{textX - pad, plot.axis - size - 3f * density,
			textX + textWidth + pad, plot.axis};
	}

	private static void paintAxis(List<Primitive> shapes, Request request, Plot plot,
	                              float density)
	{
		paintAxis(shapes, request, plot, density, null);
	}

	private static void paintAxis(List<Primitive> shapes, Request request, Plot plot,
	                              float density, float[] keepClear)
	{
		shapes.add(Primitive.line(plot.left, plot.axis, plot.right, plot.axis, COLOR_GRID,
			density));
		long span = request.toMs - request.fromMs;
		if (span <= 0L)
		{
			return;
		}
		long origin = (request.tripStartMs > 0L) ? request.tripStartMs : request.fromMs;
		float size = 9f * density;
		// the step is the smallest one whose labels still have room for the width
		// of their own text: two labels never overlap, whatever the window is
		String widest = GraphText.offsetOf(span);
		float needed = GraphText.widthOf(widest, size) + 8f * density;
		long step = AXIS_STEPS[AXIS_STEPS.length - 1];
		for (long candidate : AXIS_STEPS)
		{
			float spacing = plot.width() * candidate / (float) span;
			if (spacing >= needed)
			{
				step = candidate;
				break;
			}
		}
		// round times from the start of the trip: 0:00, 0:30, 1:00
		long first = origin;
		while (first < request.fromMs)
		{
			first += step;
		}
		for (long ts = first; ts <= request.toMs; ts += step)
		{
			float x = xOf(ts, request, plot);
			String label = GraphText.offsetOf(ts - origin);
			float width = GraphText.widthOf(label, size);
			if (x - width / 2f < plot.left || x + width / 2f > plot.right)
			{
				continue;
			}
			// the label goes only where the finger's time is not: a label half
			// covered by it left its grey ends showing around the yellow digits
			boolean covered = keepClear != null
				&& x - width / 2f - 2f * density < keepClear[2]
				&& x + width / 2f + 2f * density > keepClear[0];
			if (covered)
			{
				continue;
			}
			shapes.add(Primitive.line(x, plot.axis - 3f * density, x, plot.axis, COLOR_GRID,
				density));
			// the text sits above the line, never on the graph
			shapes.add(Primitive.text(x - width / 2f, plot.axis - 13f * density, label,
				COLOR_DIM, size));
		}
		if (request.demo)
		{
			// at the far right of the axis, in the room the scale column leaves
			float demoSize = 9f * density;
			String demo = (request.demoText == null || request.demoText.length() == 0)
				? "DEMO" : request.demoText;
			float demoWidth = request.demoWidth > 0f
				? request.demoWidth : GraphText.widthOf(demo, demoSize);
			// right aligned on a margin, and never past the edge of the page
			float demoX = Math.max(plot.left, request.width - 2f * density - demoWidth);
			shapes.add(Primitive.text(demoX, plot.axis - 13f * density, demo, COLOR_DIM,
				demoSize));
		}
	}

	/**
	 * @param request what is drawn
	 * @return the left edge of the plot area, where the time is drawn
	 */
	public static float plotLeft(Request request)
	{
		return plotOf(request, request.density <= 0f ? 1f : request.density).left;
	}

	/**
	 * @param request what is drawn
	 * @return the right edge of the plot area, where the scale column starts
	 */
	public static float plotRight(Request request)
	{
		return plotOf(request, request.density <= 0f ? 1f : request.density).right;
	}

	/**
	 * @param request what is drawn
	 * @return the width of the plot area
	 */
	public static float plotWidth(Request request)
	{
		return Math.max(1f, plotRight(request) - plotLeft(request));
	}

	/**
	 * Where a moment is on the screen. Every shape of a drawing uses this, so a
	 * mark, its reading and a tap always agree.
	 *
	 * @param tsMs the moment
	 * @param request what is drawn
	 * @return the x in pixels
	 */
	public static float xOf(long tsMs, Request request)
	{
		return xOf(tsMs, request, plotOf(request, request.density <= 0f ? 1f : request.density));
	}

	private static float xOf(long tsMs, Request request, Plot plot)
	{
		long span = Math.max(1L, request.toMs - request.fromMs);
		double part = (double) (tsMs - request.fromMs) / span;
		return (float) (plot.left + part * plot.width());
	}

	/**
	 * @param xPx a place on the screen
	 * @param request what is drawn
	 * @return the moment at that place, clamped to the window
	 */
	public static long timeAt(float xPx, Request request)
	{
		Plot plot = plotOf(request, request.density <= 0f ? 1f : request.density);
		float width = Math.max(1f, plot.width());
		double part = (xPx - plot.left) / width;
		if (part < 0.0)
		{
			part = 0.0;
		}
		if (part > 1.0)
		{
			part = 1.0;
		}
		return request.fromMs + (long) (part * (request.toMs - request.fromMs));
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
