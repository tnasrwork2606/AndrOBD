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

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The protocol object and its static state live as long as the app process, so a
 * demo run, a disconnect and the next real connection share them. Each of these
 * tests runs all of it in one process, the way the phone does, and asks the same
 * three things every time: live data comes back within ten seconds of the setup
 * finishing, never more than one command is on the line, and nothing the demo
 * played is taken as the car's data.
 */
public class LinkLifecycleTest
{
	/** live data must be back this long after the adapter setup finished */
	private static final long LIVE_DATA_LIMIT_MS = 10000L;

	private ElmProt prot;
	private final AtomicInteger liveAnswers = new AtomicInteger();
	private final Set<Integer> answeredPids = Collections.synchronizedSet(new HashSet<Integer>());

	@Before
	public void freshApp()
	{
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
		DemoRunner.stop();
		ObdProt.resetLinkState();
		ObdProt.resetFixedPid();
		LiveValues.clear();
		liveAnswers.set(0);
		answeredPids.clear();
		prot = new ElmProt();
		prot.reset();
		ObdProt.setPidDataListener(new ObdProt.PidDataListener()
		{
			@Override
			public void onPidData(int service, int pid, long timestampMs)
			{
				if (service == ObdProt.OBD_SVC_DATA && pid != 0)
				{
					answeredPids.add(Integer.valueOf(pid));
					liveAnswers.incrementAndGet();
				}
			}
		});
	}

	@After
	public void stopEverything()
	{
		DemoRunner.stop();
		ObdProt.setPidDataListener(null);
		ObdProt.resetLinkState();
		ObdProt.resetFixedPid();
		LiveValues.clear();
	}

	/**
	 * A demo run answers every request by itself, so it leaves answers, a live
	 * data flag and timestamps behind. The car which is connected next must not
	 * inherit any of it.
	 */
	@Test
	public void aDemoRunThenARealConnectionStartsLiveDataWithoutDemoValues()
	{
		playDemo(ObdProt.OBD_SVC_DATA);
		DemoRunner.stop();
		assertFalse("the demo is stopped", DemoRunner.isRunning());
		// the demo thread has really ended: no further answer arrives. Only then is
		// the state it left behind the state the next connection would inherit.
		long lastRx = prot.getLastRxMs();
		long quietSince = System.currentTimeMillis();
		while (System.currentTimeMillis() - quietSince < 2000L)
		{
			waitFor(50);
			if (prot.getLastRxMs() != lastRx)
			{
				lastRx = prot.getLastRxMs();
				quietSince = System.currentTimeMillis();
			}
		}
		// A demo answer must not outlive the demo: ServiceSupervisor takes this flag
		// as proof that the adapter is set up, so a leftover demo value could start
		// live requests during the setup of the real connection which follows.
		assertFalse("the demo's live data does not outlive the demo",
			ObdProt.isLiveDataSeen());

		// what the app does when the car is connected
		prot.reset();
		assertFalse("a demo answer is not proof that a car is set up", ObdProt.isLiveDataSeen());
		assertFalse("the new connection starts with a free line", ObdProt.isCommandOutstanding());
		assertEquals("nothing was left on the line", 0, prot.getDoubleSent());

		FakeAdapter car = new FakeAdapter(prot);
		connect(car);
		assertTrue("live data comes back within " + LIVE_DATA_LIMIT_MS + " ms",
			waitForLiveData(LIVE_DATA_LIMIT_MS));
		assertTrue("the car's own live data arrived: " + answeredPids,
			answeredPids.contains(Integer.valueOf(0x0C)));
		assertEquals("one command at a time", 0, prot.getDoubleSent());
	}

	/**
	 * A connection which is stopped in the middle of a stall leaves a command on
	 * the line which nobody will ever answer. The next connection has to start
	 * with a free line, or it waits for a prompt which was never sent.
	 */
	@Test
	public void aConnectionStoppedDuringAStallThenANewOneStartsLiveData()
	{
		// a car which never answers: one command stays on the line and the next one
		// waits behind it
		FakeAdapter silent = new FakeAdapter(prot);
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		assertTrue("the command is on the line", ObdProt.isCommandOutstanding());
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		assertTrue("a second request waits behind it", ObdProt.isBusy());
		// the answer and its prompt are lost, and the protocol counts the command as
		// lost: from now on it throws away whatever arrives until the line has been
		// quiet for a second
		assertTrue("the lost command is dropped",
			prot.tick(System.currentTimeMillis() + ElmProt.SETUP_TIMEOUT_MS + 1L));

		// the connection is stopped and a new one is started
		prot.removeTelegramWriter(silent);
		prot.reset();
		assertFalse("the requests of the old connection are behind us", ObdProt.isBusy());
		assertEquals("nothing was left on the line", 0, prot.getDoubleSent());

		FakeAdapter car = new FakeAdapter(prot);
		connect(car);
		assertTrue("live data comes back within " + LIVE_DATA_LIMIT_MS + " ms",
			waitForLiveData(LIVE_DATA_LIMIT_MS));
		assertTrue("the car's own live data arrived: " + answeredPids,
			answeredPids.contains(Integer.valueOf(0x0C)));
		assertEquals("one command at a time", 0, prot.getDoubleSent());
	}

	/**
	 * The same, with the demo stopped while the freeze frame screen is open: the
	 * freeze frame requests are queued on the demo's line and must not follow the
	 * car into the next connection.
	 */
	@Test
	public void aDemoStoppedDuringAFreezeFrameReadThenARealConnectionStartsLiveData()
	{
		playDemo(ObdProt.OBD_SVC_FREEZEFRAME);
		DemoRunner.stop();
		assertFalse("the demo is stopped", DemoRunner.isRunning());

		prot.reset();
		assertFalse("the new connection starts with a free line", ObdProt.isCommandOutstanding());

		FakeAdapter car = new FakeAdapter(prot);
		connect(car);
		assertTrue("live data comes back within " + LIVE_DATA_LIMIT_MS + " ms",
			waitForLiveData(LIVE_DATA_LIMIT_MS));
		assertTrue("the car's own live data arrived: " + answeredPids,
			answeredPids.contains(Integer.valueOf(0x0C)));
		assertEquals("one command at a time", 0, prot.getDoubleSent());
	}

	/**
	 * Starting and stopping the demo again and again, one after the other, in one
	 * process: every stop has to end its thread and leave nothing which the next
	 * connection could inherit. Twenty rounds here, because one stop costs about
	 * half a second of thread teardown: two hundred rounds took over a hundred
	 * seconds and do not belong in the suite which runs on every change.
	 */
	@Test
	public void twentyStartsAndStopsLeaveNothingBehind()
	{
		for (int i = 0; i < 20; i++)
		{
			assertTrue("the demo starts, round " + i, DemoRunner.start(prot));
			assertTrue("the demo stops, round " + i, DemoRunner.stopAndReport());
			assertFalse("no demo data is left, round " + i, ObdProt.isLiveDataSeen());
			assertFalse("nothing is on the line, round " + i, ObdProt.isCommandOutstanding());
		}
	}

	/**
	 * The demo stopped while the freeze frame screen is reading: the answers it was
	 * playing must not go on arriving after the stop.
	 */
	@Test
	public void aDemoStoppedDuringAFreezeFrameReadStopsAnswering()
	{
		assertTrue(DemoRunner.start(prot));
		prot.setService(ObdProt.OBD_SVC_FREEZEFRAME, true);
		long deadline = System.currentTimeMillis() + 5000L;
		while (System.currentTimeMillis() < deadline && prot.getLastRxMs() <= 0L)
		{
			waitFor(20);
		}
		assertTrue("the demo answered", prot.getLastRxMs() > 0L);

		assertTrue("the demo thread ended with the stop", DemoRunner.stopAndReport());
		long lastRx = prot.getLastRxMs();
		waitFor(500);
		assertEquals("no demo answer arrives after the stop", lastRx, prot.getLastRxMs());
		assertFalse("and no demo data is left", ObdProt.isLiveDataSeen());
	}

	/** run the demo for a moment, with that service open */
	private void playDemo(int service)
	{
		assertTrue("the demo starts", DemoRunner.start(prot));
		prot.setService(service, true);
		long deadline = System.currentTimeMillis() + 5000L;
		while (System.currentTimeMillis() < deadline && prot.getLastRxMs() <= 0L)
		{
			waitFor(20);
		}
		assertTrue("the demo answered", prot.getLastRxMs() > 0L);
		waitFor(100);
	}

	/** the adapter setup, the way a car does it, then live data is asked for */
	private void connect(FakeAdapter car)
	{
		car.clear();
		// this car answers its live data with a value of its own
		car.answer("010C", "410C1B5C");
		// whatever the demo answered is not this connection's data
		liveAnswers.set(0);
		answeredPids.clear();
		// the new connection resets the adapter itself, and this car answers it
		prot.reset();
		pumpUntil(car, ElmProt.STAT.ECU_DETECTED, 40);
		assertEquals("the adapter found the ECU", ElmProt.STAT.ECU_DETECTED, prot.getStatus());
		ObdProt.setFixedPid(new int[]{0x0C});
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		pumpUntilLiveData(car, LIVE_DATA_LIMIT_MS);
	}

	private void pumpUntil(FakeAdapter car, ElmProt.STAT status, int limit)
	{
		for (int i = 0; i < limit && prot.getStatus() != status; i++)
		{
			if (car.pump() == null)
			{
				break;
			}
		}
	}

	private void pumpUntilLiveData(FakeAdapter car, long limitMs)
	{
		long deadline = System.currentTimeMillis() + limitMs;
		while (System.currentTimeMillis() < deadline && liveAnswers.get() == 0)
		{
			if (car.pump() == null)
			{
				waitFor(10);
			}
		}
	}

	private boolean waitForLiveData(long limitMs)
	{
		long deadline = System.currentTimeMillis() + limitMs;
		while (System.currentTimeMillis() < deadline)
		{
			if (liveAnswers.get() > 0)
			{
				return true;
			}
			waitFor(20);
		}
		return liveAnswers.get() > 0;
	}

	private void waitFor(int millis)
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
}
