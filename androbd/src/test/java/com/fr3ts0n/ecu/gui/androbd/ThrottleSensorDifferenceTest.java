package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * The calculated variable of the graph: (TP_B% x 0.8 - TP%) x 0.05 volts, from
 * two readings of the same moment.
 */
public class ThrottleSensorDifferenceTest
{
	private static final long START = 1_700_000_000_000L;

	@Test
	public void twoReadingsOfTheSameMomentGiveTheVoltage()
	{
		// the values the demo drive produces: TP 20 %, TP_B 46.25 %
		assertEquals(0.85, ThrottleSensorDifference.volts(20.0, 46.25), 0.0001);
		assertEquals(0.85, ThrottleSensorDifference.volts(20.0, START, 46.25, START + 300L),
			0.0001);
	}

	@Test
	public void twoReadingsTooFarApartAreNoValue()
	{
		assertTrue("half a second is the limit",
			Double.isNaN(ThrottleSensorDifference.volts(20.0, START, 46.25, START + 600L)));
	}

	@Test
	public void aMissingSideIsNoValue()
	{
		assertTrue(Double.isNaN(ThrottleSensorDifference.volts(Double.NaN, 46.25)));
		assertTrue(Double.isNaN(ThrottleSensorDifference.volts(20.0, Double.NaN)));
	}

	@Test
	public void theSeriesPairsEveryReadingOnce()
	{
		List<TripSeries.Point> tp = new ArrayList<TripSeries.Point>();
		List<TripSeries.Point> tpB = new ArrayList<TripSeries.Point>();
		// the first sensor is read one more time than the second one, the way a
		// trip really ends: there is a reading after every second-sensor reading
		for (int i = 0; i < 6; i++)
		{
			tp.add(new TripSeries.Point(START + i * 1000L, 20.0));
		}
		for (int i = 0; i < 5; i++)
		{
			tpB.add(new TripSeries.Point(START + i * 1000L + 200L, 46.25));
		}
		// a second sensor reading with no partner of its own
		tpB.add(new TripSeries.Point(START + 20000L, 46.25));

		TripSeries.Variable difference = ThrottleSensorDifference.series(
			TripSeries.variable(ThrottleSensorDifference.PID_TP, 0, "TP", "%", tp),
			TripSeries.variable(ThrottleSensorDifference.PID_TP_B, 0, "TP_B", "%", tpB));

		assertEquals("one value per pair", 5, difference.size());
		for (TripSeries.Point point : difference.points)
		{
			assertEquals(0.85, point.value, 0.0001);
		}
	}

	@Test
	public void aReadingWithNothingAfterItCannotBeProvenSteady()
	{
		// the last second-sensor reading of a trip: the first sensor was read
		// before it and never after, so the throttle cannot be proven steady
		List<TripSeries.Point> tp = new ArrayList<TripSeries.Point>();
		List<TripSeries.Point> tpB = new ArrayList<TripSeries.Point>();
		tp.add(new TripSeries.Point(START, 20.0));
		tpB.add(new TripSeries.Point(START + 300L, 46.25));
		TripSeries.Variable difference = ThrottleSensorDifference.series(
			TripSeries.variable(ThrottleSensorDifference.PID_TP, 0, "TP", "%", tp),
			TripSeries.variable(ThrottleSensorDifference.PID_TP_B, 0, "TP_B", "%", tpB));
		assertEquals("no point, rather than a guess", 0, difference.size());
	}

	@Test
	public void aPairIsPlacedWhenBothReadingsExist()
	{
		List<TripSeries.Point> tp = new ArrayList<TripSeries.Point>();
		List<TripSeries.Point> tpB = new ArrayList<TripSeries.Point>();
		tp.add(new TripSeries.Point(START, 20.0));
		// the throttle is still at twenty when it is read again
		tp.add(new TripSeries.Point(START + 600L, 20.0));
		tpB.add(new TripSeries.Point(START + 300L, 46.25));
		TripSeries.Variable difference = ThrottleSensorDifference.series(
			TripSeries.variable(ThrottleSensorDifference.PID_TP, 0, "TP", "%", tp),
			TripSeries.variable(ThrottleSensorDifference.PID_TP_B, 0, "TP_B", "%", tpB));
		assertEquals(1, difference.size());
		assertEquals("the later of the two times", START + 300L, difference.points.get(0).tsMs);
	}

	@Test
	public void aPairTakenWhileTheThrottleMovesIsKeptAsAnEstimate()
	{
		List<TripSeries.Point> tp = new ArrayList<TripSeries.Point>();
		List<TripSeries.Point> tpB = new ArrayList<TripSeries.Point>();
		// the throttle goes from twenty to forty between the two first-sensor
		// readings, so the pair cannot be proven steady
		tp.add(new TripSeries.Point(START, 20.0));
		tp.add(new TripSeries.Point(START + 600L, 40.0));
		tpB.add(new TripSeries.Point(START + 300L, 46.25));
		TripSeries.Variable difference = ThrottleSensorDifference.series(
			TripSeries.variable(ThrottleSensorDifference.PID_TP, 0, "TP", "%", tp),
			TripSeries.variable(ThrottleSensorDifference.PID_TP_B, 0, "TP_B", "%", tpB));

		assertEquals("the value is kept, not thrown away", 1, difference.size());
		TripSeries.Point point = difference.points.get(0);
		assertTrue("and it says it is an estimate", point.estimated);
		assertEquals("from the nearer of the two first-sensor readings", 0.85,
			point.value, 0.0001);
	}

	@Test
	public void aSteadyPairIsNoEstimate()
	{
		List<TripSeries.Point> tp = new ArrayList<TripSeries.Point>();
		List<TripSeries.Point> tpB = new ArrayList<TripSeries.Point>();
		tp.add(new TripSeries.Point(START, 20.0));
		tp.add(new TripSeries.Point(START + 600L, 21.0));
		tpB.add(new TripSeries.Point(START + 300L, 46.25));
		TripSeries.Variable difference = ThrottleSensorDifference.series(
			TripSeries.variable(ThrottleSensorDifference.PID_TP, 0, "TP", "%", tp),
			TripSeries.variable(ThrottleSensorDifference.PID_TP_B, 0, "TP_B", "%", tpB));

		assertEquals(1, difference.size());
		assertFalse("a steady pair is a reading", difference.points.get(0).estimated);
	}
}
