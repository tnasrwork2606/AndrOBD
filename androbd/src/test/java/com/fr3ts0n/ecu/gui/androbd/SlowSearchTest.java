/*
 * Yaris Monitor - a real adapter searches through the protocols before it finds the car
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.ecu.prot.obd.SupportedPids;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His review of 8b20af8b: after ATSP0 a real ELM327 searches through the protocols, and a
 * K-line car needs a slow init. Any character which arrives during that search stops it and
 * the adapter answers STOPPED. A build which gives up on the search after two seconds never
 * connects to a car which needs three seconds or more; 197cba74 connects to all of them.
 * <p>
 * The bench plays the search now, and this keeps it in the bench for the future: the first
 * request to the car after ATSP0 takes SL ms, and a command inside that time stops it.
 */
public class SlowSearchTest
{
	private static final long START = 1_700_000_000_000L;
	private static final long STEP_MS = 250L;
	private static final long TICK_MS = 1000L;

	/** how long the search takes, from a fast one to a K-line slow init */
	private static final long[] SEARCH_MS = {1500L, 3000L, 6000L, 12000L};
	private static final String[] CARS = {"Yaris", "Honda", "BMW"};
	/** awake from the start, asleep for a minute, asleep for three */
	private static final long[] ASLEEP_MS = {0L, 60000L, 180000L};

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;
	private ServiceSupervisor supervisor;

	@Before
	public void setUp()
	{
		PollPlanner.setEnabled(true);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.readiness().reset();
	}

	private void newBench(String car, long searchMs)
	{
		PollPlanner.setEnabled(false);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		ObdProt.resetLinkState();
		ObdProt.resetFixedPid();
		ObdProt.readiness().reset();
		PollPlanner.reset();
		SupportedPids.reset();
		PollPlanner.setEnabled(true);
		sinceTickMs = 0L;
		LiveDataValues.clearAll();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		supervisor = new ServiceSupervisor();
		link.driveWith(supervisor);
		link.stopAutoDrive();
		link.setStepMs(STEP_MS);
		link.answerEvery(STEP_MS);
		link.slowSearch(searchMs);
		if ("Honda".equals(car))
		{
			ObdProt.setCanProtocol(true);
			link.answerDetectionFromTwoComputers("18DAF111", "18DAF11D");
			link.answerWithHeaders(true);
			link.answerProtocol("AUTO, ISO 15765-4 (CAN 29/500)");
		}
		else if ("BMW".equals(car))
		{
			ObdProt.setCanProtocol(true);
			link.answerDetectionFromTwoComputers("7E8", "7E9");
			link.answerWithHeaders(true);
			link.answerProtocol("AUTO, ISO 15765-4 (CAN 11/500)");
		}
		else
		{
			link.answerProtocol("AUTO, ISO 9141-2");
		}
	}

	/** the milliseconds since the supervisor's last tick, across the calls to run() */
	private long sinceTickMs;

	private void run(long ms)
	{
		long done = 0L;
		while (done < ms)
		{
			link.advance(STEP_MS);
			done += STEP_MS;
			sinceTickMs += STEP_MS;
			if (sinceTickMs >= TICK_MS)
			{
				sinceTickMs -= TICK_MS;
				link.tickSupervisor();
			}
		}
	}

	/** @return true when the app found the car and the live data runs */
	private boolean connected()
	{
		return link.liveAnswers() > 0
			&& (prot.getStatus() == ElmProt.STAT.ECU_DETECTED
				|| prot.getStatus() == ElmProt.STAT.CONNECTED);
	}

	private List<String> runAll()
	{
		List<String> problems = new ArrayList<String>();
		for (String car : CARS)
		{
			for (long searchMs : SEARCH_MS)
			{
				for (long asleepMs : ASLEEP_MS)
				{
					newBench(car, searchMs);
					prot.reset();
					if (asleepMs > 0L)
					{
						link.carOff("UNABLE TO CONNECT", clock.nowMs + asleepMs);
						run(asleepMs);
					}
					long waited = 0L;
					while (!connected() && waited < 60000L)
					{
						run(STEP_MS);
						waited += STEP_MS;
					}
					String where = car + " / search " + searchMs + " ms / "
						+ (asleepMs == 0L ? "awake from the start"
							: "asleep " + (asleepMs / 1000) + " s");
					if (!connected())
					{
						problems.add(where + ": never connected, status " + prot.getStatus()
							+ ", " + link.stoppedSearches() + " stopped searches");
						continue;
					}
					/* the detection of the computers follows the first live data in the
					   request stream, so it is judged a little after the connection */
					/* the poll runs through the list of the engine, so the three values
					   need a few seconds of live data before they are all there */
					run(10000L);
					/* his review after b14: the data itself, not only the commands. A
					   car whose supported list came from the second computer answers
					   0105 and 0121 and never asks for rpm, speed or throttle. */
					if (!LiveDataValues.complete())
					{
						problems.add(where + ": the live data is not there, "
							+ LiveDataValues.text());
					}
					if (link.stoppedSearches() != 0)
					{
						problems.add(where + ": " + link.stoppedSearches()
							+ " stopped searches");
					}
					if ("Honda".equals(car))
					{
						if (!prot.getEcuAddresses().contains(Integer.valueOf(0x18DAF111))
							|| !prot.getEcuAddresses().contains(Integer.valueOf(0x18DAF11D)))
						{
							problems.add(where + ": computers " + prot.getEcuAddresses());
						}
						if (link.filterAddress() != 0x18DAF111)
						{
							problems.add(where + ": the filter is 0x"
								+ Integer.toHexString(link.filterAddress()));
						}
					}
					else if ("BMW".equals(car)
						&& !prot.getEcuAddresses().contains(Integer.valueOf(0x7E8)))
					{
						problems.add(where + ": computers " + prot.getEcuAddresses());
					}
				}
			}
		}
		return problems;
	}

	@Test(timeout = 120000)
	public void aSlowSearchStillFindsTheCar()
	{
		List<String> problems = runAll();
		assertTrue("the slow search: " + problems, problems.isEmpty());
	}
}
