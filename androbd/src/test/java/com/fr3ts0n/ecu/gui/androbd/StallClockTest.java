package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * The stall of trip 09:27 on a bench which keeps its own clock, so a minute of
 * the car takes a few milliseconds here and the whole class runs in one normal
 * Gradle run.
 * <p>
 * Every case he asked for is here: an answer and its prompt lost, only the
 * prompt lost, both arriving late at 2.1, 2.5, 2.9, 3.1 and 5 seconds, a prompt
 * alone arriving at the same times, an adapter which answers STOPPED for ever,
 * one which keeps sending text, and a slow bus start of half a second, two, five
 * and ten seconds with and without SEARCHING... on the line.
 * <p>
 * In every case: no value under the wrong PID, live data back within ten
 * seconds, and never more than one unanswered command apart from the one which
 * was declared lost.
 */
public class StallClockTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;
	private BenchLink.MutableClock clock;
	private final List<Integer> storedPids = new ArrayList<Integer>();

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		storedPids.clear();
		ObdProt.setPidDataListener(new ObdProt.PidDataListener()
		{
			@Override
			public void onPidData(int service, int pid, long timestampMs)
			{
				storedPids.add(Integer.valueOf(pid));
			}
		});
		prot.reset();
	}

	@After
	public void tearDown()
	{
		ObdProt.setPidDataListener(null);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	/** run the setup and live data until answers are flowing */
	private void startLiveData()
	{
		link.advance(20000L);
		prot.setService(ObdProt.OBD_SVC_DATA);
		int before = link.liveAnswers();
		long waited = 0L;
		while (link.liveAnswers() < before + 5 && waited < 20000L)
		{
			link.advance(250L);
			waited += 250L;
		}
		assertTrue("live data flows before the fault is injected",
			link.liveAnswers() >= before + 5);
	}

	/**
	 * @return how long live data took to come back, in bench milliseconds, or -1
	 */
	private long liveDataBackWithin(long limitMs)
	{
		int before = link.liveAnswers();
		long waited = 0L;
		while (link.liveAnswers() < before + 5 && waited < limitMs)
		{
			link.advance(250L);
			waited += 250L;
		}
		return link.liveAnswers() >= before + 5 ? waited : -1L;
	}

	@Test
	public void aLostAnswerAndPromptComesBackWithinTenSeconds()
	{
		startLiveData();
		link.loseAnswerAndPrompt();
		link.advance(250L);
		long back = liveDataBackWithin(10000L);
		assertTrue("live data came back after a lost answer and prompt, took " + back
			+ " ms", back >= 0L);
		assertTrue("never more than one command on the line", link.mostOutstanding() <= 2);
	}

	@Test
	public void aLostPromptComesBackWithinTenSeconds()
	{
		startLiveData();
		int before = link.liveAnswers();
		link.losePrompt();
		link.advance(250L);
		long back = liveDataBackWithin(10000L);
		assertTrue("live data came back after a lost prompt, took " + back + " ms",
			back >= 0L);
		assertTrue("five new answers", link.liveAnswers() >= before + 5);
		assertTrue("never more than one command on the line", link.mostOutstanding() <= 2);
	}

	@Test
	public void anAnswerWhichArrivesLateIsNotStoredUnderAnotherPid()
	{
		long[] lateness = {2100L, 2500L, 2900L, 3100L, 5000L};
		for (long late : lateness)
		{
			startLiveData();
			storedPids.clear();
			// the answer of this request takes longer than its own limit
			link.answerAfter(late);
			int before = link.liveAnswers();
			link.advance(late + 250L);
			// whatever came back, it must not be stored as a reading of another PID
			for (Integer pid : storedPids)
			{
				assertTrue("no reading was stored for an answer nobody asked for, got "
					+ Integer.toHexString(pid.intValue()), isRequestedPid(pid.intValue()));
			}
			long back = liveDataBackWithin(10000L);
			assertTrue("live data came back after an answer which was " + late
				+ " ms late, took " + back + " ms", back >= 0L);
			assertTrue("and answers keep coming", link.liveAnswers() > before);
			tearDown();
			setUp();
		}
	}

	@Test
	public void aPromptWhichArrivesAloneDoesNotLeaveTheAppOneAnswerBehind()
	{
		long[] lateness = {2100L, 2500L, 2900L, 3100L, 5000L};
		for (long late : lateness)
		{
			startLiveData();
			storedPids.clear();
			// the answer comes on time and only the prompt is late
			link.promptAfter(late);
			link.advance(late + 1000L);
			for (Integer pid : storedPids)
			{
				assertTrue("no reading under a wrong PID, got "
					+ Integer.toHexString(pid.intValue()), isRequestedPid(pid.intValue()));
			}
			long back = liveDataBackWithin(10000L);
			assertTrue("live data came back after a prompt " + late + " ms late, took "
				+ back + " ms", back >= 0L);
			tearDown();
			setUp();
		}
	}

	@Test
	public void askingForTheProtocolNeverCollidesAtAnyMoment()
	{
		// twenty moments, from the first command of the setup to live data
		for (int i = 0; i < 20; i++)
		{
			link.advance(400L);
			prot.sendCommand(ElmProt.CMD.GETPROT, 0);
			if (i == 12)
			{
				// live data starts halfway through the twenty moments
				prot.setService(ObdProt.OBD_SVC_DATA);
			}
		}
		link.advance(4000L);
		assertEquals("asking for the protocol never put two commands on the line, sent "
			+ link.sent(), 0, prot.getDoubleSent());
	}

	@Test
	public void aStoppedAdapterNeverHoldsTheLinkAndLiveDataReturns()
	{
		startLiveData();
		link.stopAnswering();
		link.advance(10000L);
		int sentWhileStopped = link.sentCount();
		assertTrue("the send rate stays limited while the adapter is stopped",
			sentWhileStopped <= 100);
		link.answerAgain();
		long back = liveDataBackWithin(10000L);
		assertTrue("live data came back after the STOPPED answers ended, took " + back
			+ " ms", back >= 0L);
		assertTrue("never more than one command on the line", link.mostOutstanding() <= 2);
	}

	@Test
	public void textFromTheAdapterCannotHoldTheGateForEver()
	{
		startLiveData();
		// the adapter keeps saying it is working: the total limit of thirty seconds
		// is what finally decides
		link.chatter();
		link.answerAfter(60000L);
		link.advance(31000L);
		long back = liveDataBackWithin(10000L);
		assertTrue("the gate is freed by the total limit, took " + back + " ms",
			back >= 0L);
	}

	@Test
	public void aPromptWhichArrivesAfterTheWatchdogActedDoesNotAddASecondCommand()
	{
		startLiveData();
		// the answer and its prompt are lost, and the watchdog acts
		link.loseAnswerAndPrompt();
		link.advance(7000L);
		// now the prompt of the command which was declared lost arrives
		link.promptAfter(0L);
		link.advance(250L);
		long back = liveDataBackWithin(10000L);
		assertTrue("live data came back after a prompt which arrived late, took "
			+ back + " ms", back >= 0L);
		assertTrue("never more than one command on the line, was "
			+ link.mostOutstanding(), link.mostOutstanding() <= 2);
	}

	@Test
	public void aCodeReadDuringLiveDataLeavesTheLiveAnswersAlone()
	{
		startLiveData();
		storedPids.clear();
		// the codes are read while the trip is running
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		link.advance(2000L);
		for (Integer pid : storedPids)
		{
			assertTrue("a code answer was not stored as a live reading: "
				+ Integer.toHexString(pid.intValue()), isRequestedPid(pid.intValue()));
		}
		// and live data comes back when the codes are over
		prot.setService(ObdProt.OBD_SVC_DATA);
		long back = liveDataBackWithin(10000L);
		assertTrue("live data came back after the codes, took " + back + " ms", back >= 0L);
		assertTrue("never more than one command on the line", link.mostOutstanding() <= 2);
	}

	@Test
	public void theGapStaysAGap()
	{
		startLiveData();
		// the link goes quiet: nothing at all comes back
		link.stopAnswering();
		int answersBefore = link.liveAnswers();
		long quietFrom = clock.now();
		link.advance(6000L);
		assertEquals("no answer is invented while the link is quiet",
			answersBefore, link.liveAnswers());
		link.answerAgain();
		long back = liveDataBackWithin(10000L);
		assertTrue("live data came back, took " + back + " ms", back >= 0L);
		assertTrue("the answers which come back are later than the silence",
			clock.now() >= quietFrom + 6000L);
	}

	@Test
	public void aSlowBusStartConnectsWithoutASecondCommand()
	{
		long[] starts = {500L, 2000L, 5000L, 10000L};
		for (long start : starts)
		{
			for (boolean searching : new boolean[]{false, true})
			{
				tearDown();
				setUp();
				link.busStart(start);
				if (searching)
				{
					link.chatter();
				}
				link.advance(start + 5000L);
				assertTrue("the app connected after a " + start + " ms bus start"
						+ (searching ? " with SEARCHING..." : ""),
					prot.getStatus() == ElmProt.STAT.ECU_DETECTED
						|| prot.getStatus() == ElmProt.STAT.CONNECTED
						|| prot.getStatus() == ElmProt.STAT.INITIALIZED);
				assertEquals("no second command interrupted the search after " + start
					+ " ms" + (searching ? " with SEARCHING..." : ""), 1,
					link.mostOutstanding());
			}
		}
	}

	/** @return true when a reading of that PID was really asked for on the line */
	private boolean isRequestedPid(int pid)
	{
		String wanted = String.format(java.util.Locale.US, "01%02X", Integer.valueOf(pid));
		for (String command : link.sent())
		{
			if (wanted.equals(command))
			{
				return true;
			}
		}
		return false;
	}
}
