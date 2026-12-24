package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The demo as the trip service drives it.
 * <p>
 * On the phone the demo started, nothing was chosen, and twenty seconds later
 * sixteen PIDs were supported, one data item was in the list, and 42, 45, 47,
 * 49, 4A and 4C had never been answered. The demo reported the mask of a car it
 * is not, the trip service set service 01 without clearing the list, and the
 * protocol never asks again for a service it is already on.
 * <p>
 * These tests run the real demo thread and tick the real
 * {@link ServiceSupervisor} the way {@link TripService} ticks it, so what is
 * measured is the path the phone runs, not a hand driven one.
 */
public class DemoLiveDataTest
{
	/** the trip service ticks its service handler this often */
	private static final long TICK_MS = 20L;

	/** how long the answers may take before the test fails */
	private static final long ANSWER_DEADLINE_MS = 20000L;

	/** the trip service shortens the other service limit while the demo runs */
	private static final long DEMO_SERVICE_LIMIT_MS = 3000L;

	private ElmProt prot;
	private ServiceSupervisor supervisor;
	private TripLogic logic;
	private final Set<Integer> answered = Collections.synchronizedSet(new HashSet<Integer>());
	private final List<Long> tripStarts = Collections.synchronizedList(new ArrayList<Long>());
	private boolean demoPidsLoaded;

	@Before
	public void setUp()
	{
		resetStatics();
		prot = new ElmProt();
		prot.reset();
		supervisor = new ServiceSupervisor();
		logic = new TripLogic();
		logic.setListener(new TripLogic.Listener()
		{
			@Override
			public void onTripStarted(long timestampMs)
			{
				tripStarts.add(Long.valueOf(timestampMs));
			}

			@Override
			public void onTripEnded(long timestampMs, String reason)
			{
				// the test only counts the trips which started
			}
		});
		answered.clear();
		tripStarts.clear();
		demoPidsLoaded = false;
		// the same chain the recorder runs: answer -> reading -> trip rules
		ObdProt.setPidDataListener(new ObdProt.PidDataListener()
		{
			@Override
			public void onPidData(int service, int pid, long timestampMs)
			{
				if (service != ObdProt.OBD_SVC_DATA)
				{
					return;
				}
				answered.add(Integer.valueOf(pid));
				for (ReadingExtractor.Reading reading
					: ReadingExtractor.extract(service, pid, false))
				{
					if (reading.pid == TripStore.PID_RPM)
					{
						logic.onRpm(reading.metricValue, timestampMs);
					}
					logic.onReading(timestampMs);
				}
			}
		});
	}

	@After
	public void tearDown()
	{
		resetStatics();
	}

	/** every static the demo touches, put back before and after each test */
	private static void resetStatics()
	{
		DemoRunner.stop();
		ObdProt.setPidDataListener(null);
		ObdProt.resetFixedPid();
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
		LiveValues.clear();
	}

	/**
	 * One tick of the trip service: the demo PID list, the supervisor step and
	 * the switch to live data, exactly as {@link TripService} does it.
	 */
	private void tick()
	{
		long now = System.currentTimeMillis();
		if (!demoPidsLoaded)
		{
			demoPidsLoaded = DemoPidList.loadIfSupported(ObdProt.getSupportedPidCodes());
		}
		supervisor.setServiceLimitMs(DEMO_SERVICE_LIMIT_MS);
		ServiceSupervisor.Step step = supervisor.update(prot.getService(),
			!ObdProt.isBusy(), ObdProt.isAnswerComplete(), true,
			ObdProt.getLastLiveAnswerMs(), true, logic.isRecording(), now);
		logic.setPaused(step.pause, now);
		if (step.startLiveData)
		{
			prot.setService(ObdProt.OBD_SVC_DATA, false);
		}
		logic.tick(now);
	}

	/** run the service loop for a while */
	private void pump(long millis)
	{
		long end = System.currentTimeMillis() + millis;
		while (System.currentTimeMillis() < end)
		{
			tick();
			sleep(TICK_MS);
		}
	}

	/** run the service loop until every trip PID was answered, or the deadline */
	private List<Integer> pumpUntilEveryTripPidIsAnswered(long millis)
	{
		long end = System.currentTimeMillis() + millis;
		List<Integer> missing = missingTripPids();
		while (System.currentTimeMillis() < end && !missing.isEmpty())
		{
			tick();
			sleep(TICK_MS);
			missing = missingTripPids();
		}
		return missing;
	}

	private List<Integer> missingTripPids()
	{
		List<Integer> missing = new ArrayList<Integer>();
		for (int pid : TripPids.REQUIRED)
		{
			if (!answered.contains(Integer.valueOf(pid)))
			{
				missing.add(Integer.valueOf(pid));
			}
		}
		return missing;
	}

	private static void sleep(long millis)
	{
		try
		{
			Thread.sleep(millis);
		}
		catch (InterruptedException ex)
		{
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * The fault as he saw it: start the demo, choose nothing. Every PID a trip
	 * needs has to be answered, and the data list has to be filled.
	 */
	@Test
	public void everyTripPidIsAnsweredWhenNothingIsChosen()
	{
		assertTrue("the demo starts", DemoRunner.start(prot));
		List<Integer> missing = pumpUntilEveryTripPidIsAnswered(ANSWER_DEADLINE_MS);

		assertTrue("these trip PIDs were never answered: " + missing, missing.isEmpty());
		assertTrue("the data list is filled, was " + ObdProt.PidPvs.size(),
			ObdProt.PidPvs.size() >= TripPids.REQUIRED.length);
	}

	/**
	 * Choosing OBD Data later must give the same result: the list the demo
	 * reported is the one the app keeps.
	 */
	@Test
	public void choosingObdDataAfterThirtySecondsGivesTheSameResult()
	{
		assertTrue("the demo starts", DemoRunner.start(prot));
		pump(30000L);

		// the menu: OBD Data, which clears the lists in the protocol
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		answered.clear();
		List<Integer> missing = pumpUntilEveryTripPidIsAnswered(ANSWER_DEADLINE_MS);

		assertTrue("these trip PIDs were never answered after the choice: " + missing,
			missing.isEmpty());
	}

	/**
	 * Stopping and starting again answers everything again, and the second run
	 * records a new trip.
	 */
	@Test
	public void stoppingAndStartingAgainAnswersEverythingAndRecordsANewTrip()
	{
		assertTrue("the demo starts", DemoRunner.start(prot));
		assertTrue("the first run answers every trip PID",
			pumpUntilEveryTripPidIsAnswered(ANSWER_DEADLINE_MS).isEmpty());
		assertEquals("the first run recorded one trip", 1, tripStarts.size());
		long firstTrip = tripStarts.get(0).longValue();

		// the user stops: the demo ends and the trip is closed by the app
		DemoRunner.stop();
		logic.endNow(System.currentTimeMillis(), TripLogic.REASON_STOPPED_BY_USER);
		answered.clear();

		assertTrue("the demo starts again", DemoRunner.start(prot));
		List<Integer> missing = pumpUntilEveryTripPidIsAnswered(ANSWER_DEADLINE_MS);

		assertTrue("these trip PIDs were never answered after the restart: " + missing,
			missing.isEmpty());
		assertEquals("the second run recorded its own trip", 2, tripStarts.size());
		assertTrue("the second trip is a new one",
			tripStarts.get(1).longValue() >= firstTrip);
	}
}
