package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Items 4 and 5 of his review: an old trip keeps its whole graph, because the
 * raw readings where they still exist and one row per minute everywhere else
 * are both drawn, and a per minute variable is drawn as the smallest and
 * largest value of its minute with the average on top.
 */
public class TripMinutesTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long MINUTE = 60000L;

	private static final TripMinutes.Names NAMES = new TripMinutes.Names()
	{
		@Override
		public String nameOf(int pid)
		{
			return "PID " + Integer.toHexString(pid);
		}

		@Override
		public String unitsOf(int pid)
		{
			return "u";
		}
	};

	private static TripStore.MinuteRow row(long minuteMs, int pid, double min, double avg,
	                                       double max, int count)
	{
		TripStore.MinuteRow row = new TripStore.MinuteRow();
		row.minuteMs = minuteMs;
		row.pid = pid;
		row.ofs = 0;
		row.min = min;
		row.avg = avg;
		row.max = max;
		row.count = count;
		return row;
	}

	/** forty raw readings of one variable, all inside the first minute */
	private static TripSeries.Variable raw(int pid, int count)
	{
		List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
		for (int i = 0; i < count; i++)
		{
			points.add(new TripSeries.Point(START + i * 1000L, 50.0));
		}
		return TripSeries.variable(pid, 0, "raw", "u", points);
	}

	private static TripSeries.Variable find(List<TripSeries.Variable> variables, int pid)
	{
		for (TripSeries.Variable variable : variables)
		{
			if (variable.pid == pid)
			{
				return variable;
			}
		}
		return null;
	}

	@Test
	public void aVariableKeepsItsLineAndGetsTheMinutesEverywhereElse()
	{
		List<TripStore.MinuteRow> rows = new ArrayList<TripStore.MinuteRow>();
		// the speed still has raw readings in its first minute, and minutes after it
		for (int i = 0; i < 3; i++)
		{
			rows.add(row(START + i * MINUTE, 0x0D, 10.0, 20.0, 30.0, 60));
		}
		List<TripSeries.Variable> rawVariables = new ArrayList<TripSeries.Variable>();
		rawVariables.add(raw(0x0D, 40));

		List<TripSeries.Variable> variables = TripMinutes.merge(rows, rawVariables, NAMES);
		assertEquals("the raw variable is not duplicated", 1, variables.size());
		TripSeries.Variable speed = variables.get(0);
		assertTrue("its raw readings are still there", speed.hasRawReadings());
		assertEquals("all forty of them", 40, speed.size());
		assertEquals("the two minutes without raw readings are added as bands",
			2, speed.bands.size());
		assertEquals("and the minute which has raw readings is not drawn twice",
			START + MINUTE + 30000L, speed.bands.get(0).tsMs);
	}

	@Test
	public void aVariableWithNoRawReadingsIsDrawnFromItsMinutes()
	{
		List<TripStore.MinuteRow> rows = new ArrayList<TripStore.MinuteRow>();
		for (int i = 0; i < 3; i++)
		{
			rows.add(row(START + i * MINUTE, 0x05, 80.0, 85.0, 90.0, 60));
		}
		List<TripSeries.Variable> rawVariables = new ArrayList<TripSeries.Variable>();
		rawVariables.add(raw(0x0D, 40));

		List<TripSeries.Variable> variables = TripMinutes.merge(rows, rawVariables, NAMES);
		assertEquals("the raw variable and the minutes of the other one", 2,
			variables.size());
		TripSeries.Variable coolant = find(variables, 0x05);
		assertTrue("it is drawn as a band", coolant.isPerMinute());
		assertFalse("it has no raw readings", coolant.hasRawReadings());
		assertEquals("one average per minute", 3, coolant.points.size());
		assertEquals("one band per minute", 3, coolant.bands.size());
		assertEquals("the average sits in the middle of its minute", START + 30000L,
			coolant.points.get(0).tsMs);
		assertEquals("the band carries the smallest value", 80.0, coolant.bands.get(0).min,
			0.0001);
		assertEquals("the band carries the largest value", 90.0, coolant.bands.get(0).max,
			0.0001);
	}

	@Test
	public void aTripWithNoMinutesKeepsOnlyItsRawReadings()
	{
		List<TripSeries.Variable> rawVariables = new ArrayList<TripSeries.Variable>();
		rawVariables.add(raw(0x0D, 40));
		assertEquals("nothing is added", 1,
			TripMinutes.merge(new ArrayList<TripStore.MinuteRow>(), rawVariables,
				NAMES).size());
		assertEquals("and nothing is added from no rows at all", 1,
			TripMinutes.merge(null, rawVariables, NAMES).size());
	}

	@Test
	public void aPerMinuteVariableIsDrawnAsABandWithItsSentence()
	{
		List<TripStore.MinuteRow> rows = new ArrayList<TripStore.MinuteRow>();
		for (int i = 0; i < 20; i++)
		{
			// a minute which varies more than the one before it
			rows.add(row(START + i * MINUTE, 0x05, 80.0 - i, 85.0, 90.0 + i, 60));
		}
		List<TripSeries.Variable> variables = TripMinutes.merge(rows,
			new ArrayList<TripSeries.Variable>(), NAMES);
		assertEquals(1, variables.size());

		GraphPainter.Request request = new GraphPainter.Request();
		request.tripStartMs = START;
		request.fromMs = START;
		request.toMs = START + 20L * MINUTE;
		request.width = 1080;
		request.height = 2340;
		request.density = 2.75f;
		request.perMinute = true;
		request.perMinuteText = "بيانات مختصرة لكل دقيقة";
		request.strips.add(new GraphPainter.Strip(variables.get(0), "الحرارة", "°C", 0));
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);

		boolean band = false;
		boolean sentence = false;
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.color == GraphPainter.COLOR_BAND)
			{
				assertTrue("a band is a filled rectangle of the height of its minute",
					shape.kind == GraphPainter.RECT && shape.y2 > shape.y1);
				band = true;
			}
			if (shape.kind == GraphPainter.TEXT
				&& "بيانات مختصرة لكل دقيقة".equals(shape.text))
			{
				sentence = true;
			}
		}
		assertTrue("the smallest and largest value of every minute is a band", band);
		assertTrue("the graph says it is one row per minute", sentence);

		float tallest = 0f;
		float shortest = Float.MAX_VALUE;
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.color == GraphPainter.COLOR_BAND)
			{
				tallest = Math.max(tallest, shape.y2 - shape.y1);
				shortest = Math.min(shortest, shape.y2 - shape.y1);
			}
		}
		assertTrue("every band has a height", shortest > 0f);
		assertFalse("the bands are not all the same", tallest == shortest);
	}

	@Test
	public void aMergedVariableDrawsItsLineAndItsBands()
	{
		List<TripStore.MinuteRow> rows = new ArrayList<TripStore.MinuteRow>();
		for (int i = 1; i < 6; i++)
		{
			rows.add(row(START + i * MINUTE, 0x0D, 10.0, 20.0, 30.0, 60));
		}
		List<TripSeries.Variable> rawVariables = new ArrayList<TripSeries.Variable>();
		rawVariables.add(raw(0x0D, 40));
		List<TripSeries.Variable> variables = TripMinutes.merge(rows, rawVariables, NAMES);

		GraphPainter.Request request = new GraphPainter.Request();
		request.tripStartMs = START;
		request.fromMs = START;
		request.toMs = START + 6L * MINUTE;
		request.width = 1080;
		request.height = 1000;
		request.density = 2.75f;
		int curve = 0xFF00FF00;
		request.strips.add(new GraphPainter.Strip(variables.get(0), "السرعة", "كم/س", curve));
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);

		boolean band = false;
		boolean line = false;
		for (GraphPainter.Primitive shape : shapes)
		{
			if (shape.color == GraphPainter.COLOR_BAND)
			{
				band = true;
			}
			if (shape.color == curve && shape.kind == GraphPainter.LINE)
			{
				line = true;
			}
		}
		assertTrue("the minutes without raw readings are drawn as a band", band);
		assertTrue("and the raw readings are drawn as the line", line);
	}
}
