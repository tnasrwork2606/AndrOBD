package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Opening a trip: a long one, one recorded before PID 01 was read, and one
 * whose car never answers PID 01. The times here are the ones in the report.
 */
public class GraphLoadTest
{
	/** the names of the variables are not what this test measures */
	private static final TripSeries.PidNames NAMES = new TripSeries.PidNames()
	{
		@Override
		public String mnemonicOf(int pid, int ofs)
		{
			return "n";
		}

		@Override
		public String unitsOf(int pid, int ofs)
		{
			return "u";
		}
	};

	private static final long START = 1_700_000_000_000L;
	/** two hours */
	private static final long TWO_HOURS_MS = 2L * 60L * 60L * 1000L;

	@Before
	public void setUp()
	{
		ObdProt.setPidDataListener(null);
		ObdProt.resetFixedPid();
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
	}

	@After
	public void tearDown()
	{
		ObdProt.setPidDataListener(null);
		ObdProt.resetFixedPid();
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
	}

	/**
	 * The readings of two hours, at the rates the poll plan really gives each
	 * group: the fast readings every 200 ms, the medium every second and the slow
	 * every five seconds.
	 */
	private static List<TripSeries.Sample> twoHours()
	{
		List<TripSeries.Sample> samples = new ArrayList<TripSeries.Sample>();
		int[][] plan = {{0x0C, 200}, {0x0D, 200}, {0x10, 200}, {0x11, 200}, {0x47, 200},
			{0x49, 1000}, {0x4A, 1000}, {0x4C, 1000},
			{0x01, 5000}, {0x04, 5000}, {0x05, 5000}, {0x06, 5000}, {0x07, 5000},
			{0x0E, 5000}, {0x0F, 5000}, {0x14, 5000}, {0x15, 5000}, {0x42, 5000},
			{0x45, 5000}};
		for (int[] entry : plan)
		{
			int pid = entry[0];
			long step = entry[1];
			for (long t = 0; t < TWO_HOURS_MS; t += step)
			{
				double value = 40.0 + (t / 1000.0) % 50.0;
				samples.add(new TripSeries.Sample(START + t, pid, 0, value));
			}
		}
		return samples;
	}

	@Test
	public void aTwoHourTripOpensWithoutFreezingTheScreen()
	{
		List<TripSeries.Sample> samples = twoHours();
		long buildStart = System.nanoTime();
		List<TripSeries.Variable> variables = TripSeries.build(samples, NAMES);
		long buildMs = (System.nanoTime() - buildStart) / 1000000L;

		assertEquals("every PID of the trip is a variable", 19, variables.size());

		// the screen draws the window it shows, not the whole trip
		GraphPainter.Request request = new GraphPainter.Request();
		int taken = 0;
		for (TripSeries.Variable variable : variables)
		{
			if (taken++ < 6)
			{
				request.strips.add(new GraphPainter.Strip(variable,
					variable.mnemonic, variable.units, 0));
			}
		}
		request.fromMs = START;
		request.toMs = START + TWO_HOURS_MS;
		request.tripStartMs = START;
		request.width = 1080;
		request.height = 1600;
		request.density = 2.75f;

		long paintStart = System.nanoTime();
		List<GraphPainter.Primitive> shapes = GraphPainter.paint(request);
		long paintMs = (System.nanoTime() - paintStart) / 1000000L;

		// a zoomed window is the normal case, and it must be quick as well
		request.fromMs = START + 3600000L;
		request.toMs = START + 3660000L;
		long zoomStart = System.nanoTime();
		List<GraphPainter.Primitive> zoomed = GraphPainter.paint(request);
		long zoomMs = (System.nanoTime() - zoomStart) / 1000000L;

		System.out.println(String.format(Locale.US,
			"two hour trip: %d readings, %d variables, build %d ms,"
				+ " whole trip %d shapes in %d ms, one minute %d shapes in %d ms",
			Integer.valueOf(samples.size()), Integer.valueOf(variables.size()),
			Long.valueOf(buildMs), Integer.valueOf(shapes.size()), Long.valueOf(paintMs),
			Integer.valueOf(zoomed.size()), Long.valueOf(zoomMs)));

		assertTrue("the readings are built in two seconds at most, was " + buildMs + " ms",
			buildMs <= 2000L);
		assertTrue("the whole trip is drawn in one second at most, was " + paintMs + " ms",
			paintMs <= 1000L);
		assertTrue("one minute of it is drawn in a quarter of a second at most, was "
			+ zoomMs + " ms", zoomMs <= 250L);
		assertTrue("something is drawn", shapes.size() > 100);
	}

	@Test
	public void aTripRecordedBeforePidOneWasReadStillOpens()
	{
		// what b8 stored: no PID 01 and no marks at all
		List<TripSeries.Sample> samples = new ArrayList<TripSeries.Sample>();
		for (long t = 0; t < 60000L; t += 200L)
		{
			samples.add(new TripSeries.Sample(START + t, 0x0D, 0, 50.0));
			samples.add(new TripSeries.Sample(START + t, 0x0C, 0, 800.0));
		}
		List<TripSeries.Variable> variables = TripSeries.build(samples, NAMES);
		assertEquals(2, variables.size());
		for (TripSeries.Variable variable : variables)
		{
			assertFalse("no PID 01 in an old trip",
				variable.pid == PollPlanner.PID_LAMP);
		}

		GraphPainter.Request request = new GraphPainter.Request();
		for (TripSeries.Variable variable : variables)
		{
			request.strips.add(new GraphPainter.Strip(variable, variable.mnemonic,
				variable.units, 0));
		}
		request.fromMs = START;
		request.toMs = START + 60000L;
		request.tripStartMs = START;
		request.width = 1080;
		request.height = 800;
		request.density = 2.75f;
		// no marks: the graph must draw without any
		assertTrue("the graph is drawn", GraphPainter.paint(request).size() > 20);
	}

	@Test
	public void aCarWhichDoesNotAnswerPidOneCreatesNoMarksAndNothingElseChanges()
	{
		FaultMomentDetector detector = new FaultMomentDetector();
		// the car never answers: no reading, no mark
		assertFalse(detector.isStarted());
		assertEquals(0, detector.getNumCodes());

		// the rest of the trip is unaffected
		List<TripSeries.Sample> samples = new ArrayList<TripSeries.Sample>();
		for (long t = 0; t < 30000L; t += 200L)
		{
			samples.add(new TripSeries.Sample(START + t, 0x0D, 0, 50.0));
		}
		List<TripSeries.Variable> variables = TripSeries.build(samples, NAMES);
		assertEquals(1, variables.size());
		TripSeries.ValueAt value = variables.get(0).valueAt(START + 15000L);
		assertTrue("the speed is still there", value.shows());
	}

	@Test
	public void aFreezeFrameAnswerIsNotALiveReadingAndMakesNoMark()
	{
		final List<Integer> services = new ArrayList<Integer>();
		ObdProt.setPidDataListener(new ObdProt.PidDataListener()
		{
			@Override
			public void onPidData(int service, int pid, long timestampMs)
			{
				services.add(Integer.valueOf(service));
			}
		});
		ElmProt prot = new ElmProt();
		prot.reset();
		// a freeze frame answer to PID 01: lamp on with one code
		prot.handleTelegram("420181000000".toCharArray());
		assertFalse("a freeze frame answer is not live data",
			services.contains(Integer.valueOf(ObdProt.OBD_SVC_DATA)));
		if (!services.isEmpty())
		{
			assertEquals("it is reported as freeze frame",
				Integer.valueOf(ObdProt.OBD_SVC_FREEZEFRAME), services.get(0));
		}
	}
}
