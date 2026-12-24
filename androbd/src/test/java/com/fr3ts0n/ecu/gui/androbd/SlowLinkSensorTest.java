package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.ObdPid;
import com.fr3ts0n.ecu.prot.obd.DemoDrive;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Vector;

/**
 * Item 2 of his review: the two throttle sensors are read about 250 ms apart
 * while the throttle moves, so a pair which was taken while the pedal was
 * moving showed peaks up to 1.64 V and dips to 0.49 V on a healthy drive.
 * <p>
 * The readings here come from the demo drive through the real poll plan, at the
 * answer rates the report uses, so what the graph draws at 4.1 answers per
 * second on his car is what is checked. Outside the eight second fault the
 * difference is 1.0 to 1.2 V, and the fault itself still shows about 0.80 V.
 */
public class SlowLinkSensorTest
{
	/** his car: about 4.1 answers per second, and the fast rates for comparison */
	private static final double[] RATES = {39.0, 8.0, 4.1};

	@Before
	public void setUp()
	{
		PollPlanner.reset();
		PollPlanner.setEnabled(true);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
		PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
	}

	/** the readings of one whole demo loop, taken the way the adapter answers */
	private static List<TripSeries.Sample> drive(double rate)
	{
		PollPlanner.reset();
		boolean slow = rate < 9.0;
		// the same group periods TripService sets for each mode
		PollPlanner.setGroupPeriods(0L, slow ? 5000L : 1000L, slow ? 30000L : 5000L);
		Vector<ObdPid> pids = new Vector<ObdPid>();
		for (int pid : TripPids.REQUIRED)
		{
			pids.add(new ObdPid(pid));
		}
		List<TripSeries.Sample> samples = new ArrayList<TripSeries.Sample>();
		long step = Math.max(1L, Math.round(1000.0 / rate));
		long now = 0L;
		while (now < DemoDrive.CYCLE_MS)
		{
			Integer pid = PollPlanner.choose(pids, now);
			now += step;
			if (pid == null || pid.intValue() == 0)
			{
				continue;
			}
			int code = pid.intValue();
			int[] payload = DemoDrive.payload(code, now);
			double value = payload[0] * 100.0 / 255.0;
			samples.add(new TripSeries.Sample(now, code, 0, value));
		}
		return samples;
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

	private static double voltsOf(TripSeries.Sample sample)
	{
		return sample.value;
	}

	@Test
	public void theDifferenceIsSteadyOutsideTheFaultAndShowsTheFault()
	{
		List<String> report = new ArrayList<String>();
		for (double rate : RATES)
		{
			List<TripSeries.Sample> samples = drive(rate);
			List<TripSeries.Variable> variables = TripSeries.build(samples, null);
			TripSeries.Variable throttle = find(variables, ThrottleSensorDifference.PID_TP);
			TripSeries.Variable throttleB = find(variables, ThrottleSensorDifference.PID_TP_B);
			assertTrue("the first throttle sensor is read at " + rate + " answers/s",
				throttle != null && throttle.size() > 1);
			assertTrue("the second throttle sensor is read at " + rate + " answers/s",
				throttleB != null && throttleB.size() > 1);

			TripSeries.Variable difference =
				ThrottleSensorDifference.series(throttle, throttleB);
			assertTrue("the difference is drawn at " + rate + " answers/s",
				difference.size() > 0);

			double lowest = Double.MAX_VALUE;
			double highest = -Double.MAX_VALUE;
			int inside = 0;
			double insideLowest = Double.MAX_VALUE;
			double insideHighest = -Double.MAX_VALUE;
			int estimates = 0;
			for (TripSeries.Point point : difference.points)
			{
				if (point.estimated)
				{
					// a value worked out while the throttle moved: a mark on the graph,
					// never one of the readings this test is about, and never on its
					// scale
					estimates++;
					continue;
				}
				double volts = point.value;
				lowest = Math.min(lowest, volts);
				highest = Math.max(highest, volts);
				long t = point.tsMs % DemoDrive.CYCLE_MS;
				boolean fault = t >= DemoDrive.FAULT_START_MS && t < DemoDrive.FAULT_END_MS;
				if (fault)
				{
					inside++;
					insideLowest = Math.min(insideLowest, volts);
					insideHighest = Math.max(insideHighest, volts);
				}
				else
				{
					assertTrue(String.format(Locale.US,
							"outside the fault the difference is 1.0 to 1.2 V at %.1f"
								+ " answers/s, was %.3f V at %d ms",
							Double.valueOf(rate), Double.valueOf(volts),
							Long.valueOf(t)),
						volts >= 1.0 && volts <= 1.2);
				}
			}
			report.add(String.format(Locale.US,
				"%.1f answers/s: %d points, %d of them estimates, %.3f..%.3f V,"
					+ " %d inside the fault, %.3f..%.3f V there",
				Double.valueOf(rate), Integer.valueOf(difference.size()),
				Integer.valueOf(estimates),
				Double.valueOf(lowest), Double.valueOf(highest), Integer.valueOf(inside),
				Double.valueOf(insideLowest), Double.valueOf(insideHighest)));

			assertTrue("the eight second fault is still drawn at " + rate + " answers/s",
				inside > 0);
			assertTrue(String.format(Locale.US,
					"the fault shows about 0.80 V at %.1f answers/s, was %.3f V",
					Double.valueOf(rate), Double.valueOf(insideLowest)),
				insideLowest >= 0.79 && insideLowest <= 0.81);
			assertTrue("the readings are the trip's own at " + rate + " answers/s, was "
					+ lowest + " V", lowest >= 0.75);
			assertTrue("and its dips too, was " + highest + " V", highest <= 1.25);
		}
		System.out.println(String.join("\n", report));
	}

	@Test
	public void aReadingWhichIsNotSteadyIsAnEstimateAndNoReading()
	{
		// the throttle moves between the two sensors being read: the value is kept,
		// but only as an estimate, which the graph draws as a hollow dot and leaves
		// out of its scale. It is never one of the readings.
		List<TripSeries.Point> tp = new ArrayList<TripSeries.Point>();
		List<TripSeries.Point> tpB = new ArrayList<TripSeries.Point>();
		tp.add(new TripSeries.Point(0L, 10.0));
		tp.add(new TripSeries.Point(500L, 30.0));
		tp.add(new TripSeries.Point(1000L, 30.0));
		tpB.add(new TripSeries.Point(300L, 50.0));
		TripSeries.Variable difference = ThrottleSensorDifference.series(
			TripSeries.variable(ThrottleSensorDifference.PID_TP, 0, "TP", "%", tp),
			TripSeries.variable(ThrottleSensorDifference.PID_TP_B, 0, "TP_B", "%", tpB));
		assertEquals("the pedal was moving: the value is kept as an estimate", 1,
			difference.size());
		assertTrue("and it says it is one", difference.points.get(0).estimated);
	}
}
