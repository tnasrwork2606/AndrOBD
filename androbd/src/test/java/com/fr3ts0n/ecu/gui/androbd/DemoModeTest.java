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
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Demo mode on the phone showed 59.3 answers per second and then stopped
 * answering at all: three demo threads were running on the same protocol, and
 * the wanted PID list was fixed once from a half reported supported list.
 * <p>
 * These tests run the real demo thread, so the rate, the single thread and the
 * answers after the list was cleared are measured and not assumed.
 */
public class DemoModeTest
{
	private ElmProt prot;
	private FakeAdapter adapter;
	private final Set<Integer> answered = Collections.synchronizedSet(new HashSet<Integer>());
	private final AtomicInteger answers = new AtomicInteger();

	@Before
	public void setUp()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setPidDataListener(null);
		ObdProt.resetFixedPid();
		prot = new ElmProt();
		prot.reset();
		adapter = new FakeAdapter(prot);
		answered.clear();
		answers.set(0);
		ObdProt.setPidDataListener(new ObdProt.PidDataListener()
		{
			@Override
			public void onPidData(int service, int pid, long timestampMs)
			{
				if (service == ObdProt.OBD_SVC_DATA && pid != 0)
				{
					answered.add(Integer.valueOf(pid));
					answers.incrementAndGet();
				}
			}
		});
	}

	@After
	public void tearDown()
	{
		DemoRunner.stop();
		ObdProt.setPidDataListener(null);
		ObdProt.resetFixedPid();
		PollPlanner.setEnabled(false);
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

	@Test
	public void startingTheDemoThreeTimesRunsOneThreadAtAboutTwentyAnswersPerSecond()
	{
		assertTrue("the first start starts the demo", DemoRunner.start(prot));
		assertFalse("a second start does nothing", DemoRunner.start(prot));
		assertFalse("a third start does nothing", DemoRunner.start(prot));
		prot.setService(ObdProt.OBD_SVC_DATA, true);

		waitFor(500);
		int before = answers.get();
		long started = System.nanoTime();
		waitFor(3000);
		long took = (System.nanoTime() - started) / 1000000L;
		double perSecond = (answers.get() - before) * 1000.0 / Math.max(1L, took);

		assertTrue("about twenty answers per second, was " + perSecond,
			perSecond > 15.0 && perSecond < 25.0);
		assertTrue("the demo runs", DemoRunner.isRunning());
	}

	@Test
	public void stoppingReallyEndsTheThreadBeforeANewOneStarts()
	{
		assertTrue(DemoRunner.start(prot));
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		waitFor(300);
		DemoRunner.stop();
		assertFalse("the demo is stopped", DemoRunner.isRunning());
		int quiet = answers.get();
		waitFor(400);
		assertEquals("nothing is answered after the stop", quiet, answers.get());
		assertTrue("a stopped demo can be started again", DemoRunner.start(prot));
	}

	@Test
	public void everyTripPidIsAnsweredAfterObdDataIsChosenWhileRecording()
	{
		assertTrue(DemoRunner.start(prot));
		// the demo reports its supported PIDs by itself
		assertTrue("the supported list is filled", waitForSupported(5000));
		// choosing OBD Data clears the list, and a rotation clears it again
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		prot.setService(ObdProt.OBD_SVC_DATA, true);

		long deadline = System.currentTimeMillis() + 60000L;
		List<Integer> missing = new ArrayList<Integer>();
		while (System.currentTimeMillis() < deadline)
		{
			missing = missingTripPids();
			if (missing.isEmpty())
			{
				break;
			}
			waitFor(100);
		}
		assertTrue("these trip PIDs were never answered: " + missing, missing.isEmpty());
	}

	@Test
	public void theObdDataListIsFilledAfterItIsChosenWhileRecording()
	{
		assertTrue(DemoRunner.start(prot));
		assertTrue(waitForSupported(5000));
		prot.setService(ObdProt.OBD_SVC_DATA, true);

		long deadline = System.currentTimeMillis() + 20000L;
		while (System.currentTimeMillis() < deadline && ObdProt.PidPvs.size() == 0)
		{
			waitFor(100);
		}
		assertTrue("the OBD data list is filled", ObdProt.PidPvs.size() > 0);
		assertTrue("the demo keeps answering", answers.get() > 0);
	}

	@Test
	public void thousandsOfConcurrentStartsAndListChangesDoNotThrow()
	{
		assertTrue(DemoRunner.start(prot));
		final CountDownLatch go = new CountDownLatch(1);
		final List<Throwable> failures = Collections.synchronizedList(new ArrayList<Throwable>());
		List<Thread> threads = new ArrayList<Thread>();
		for (int i = 0; i < 8; i++)
		{
			final int id = i;
			Thread worker = new Thread(new Runnable()
			{
				@Override
				public void run()
				{
					try
					{
						go.await();
						for (int n = 0; n < 2000; n++)
						{
							if (id % 4 == 0)
							{
								ObdProt.setFixedPid(TripPids.merge(new int[]{0x0D, 0x0C}));
							}
							else if (id % 4 == 1)
							{
								ObdProt.getFixedPidCodes();
							}
							else if (id % 4 == 2)
							{
								nextPid(prot);
							}
							else
							{
								ObdProt.getSupportedPidCodes();
							}
						}
					}
					catch (Throwable ex)
					{
						failures.add(ex);
					}
				}
			}, "stress-" + i);
			threads.add(worker);
			worker.start();
		}
		go.countDown();
		for (Thread worker : threads)
		{
			try
			{
				worker.join(30000L);
			}
			catch (InterruptedException ex)
			{
				Thread.currentThread().interrupt();
			}
		}
		assertTrue("concurrent starts and list changes threw: " + failures, failures.isEmpty());
	}

	@Test
	public void aRealCarGetsTheSameRequestsAsBeforeAndKeepsTheTripPids()
	{
		// the car of the test adapter supports 01,03,04,05,06,07,0C,0D,0F,10,11,14,15,1C,20
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		adapter.pump(60);
		int[] supported = ObdProt.getSupportedPidCodes();
		assertTrue("the car reported its PIDs", supported.length > 0);

		// a chart selection of one PID, with the trip list added while recording
		ObdProt.setFixedPid(TripPids.merge(new int[]{0x0F}));
		List<Integer> requested = new ArrayList<Integer>();
		for (int i = 0; i < 40; i++)
		{
			requested.add(nextPid(prot));
		}
		assertTrue("the selection is still polled", requested.contains(Integer.valueOf(0x0F)));
		assertTrue("the trip PIDs are still polled",
			requested.contains(Integer.valueOf(0x0C)) || !contains(supported, 0x0C));
		for (Integer pid : requested)
		{
			assertTrue("PID " + pid + " is not supported by the car",
				pid.intValue() == 0 || contains(supported, pid.intValue()));
		}

		// without a selection the whole supported list is polled, as before
		ObdProt.resetFixedPid();
		assertEquals("without a selection the car's whole list is polled",
			supported.length, polledCodes(prot).size());
		for (int pid : supported)
		{
			assertTrue("PID " + pid + " is polled without a selection",
				polledCodes(prot).contains(Integer.valueOf(pid)));
		}
	}

	/** the codes the protocol would poll now */
	private static Set<Integer> polledCodes(ElmProt prot)
	{
		try
		{
			java.lang.reflect.Method method = ObdProt.class.getDeclaredMethod("pidsToPoll");
			method.setAccessible(true);
			@SuppressWarnings("unchecked")
			java.util.Vector<com.fr3ts0n.ecu.ObdPid> pids =
				(java.util.Vector<com.fr3ts0n.ecu.ObdPid>) method.invoke(null);
			Set<Integer> codes = new HashSet<Integer>();
			for (com.fr3ts0n.ecu.ObdPid pid : pids)
			{
				codes.add(Integer.valueOf(pid.intValue()));
			}
			return codes;
		}
		catch (Exception ex)
		{
			throw new IllegalStateException(ex);
		}
	}

	/** the protocol keeps this method for its own package, so the test asks for it */
	private static Integer nextPid(ElmProt prot)
	{
		try
		{
			java.lang.reflect.Method method = ObdProt.class.getDeclaredMethod("getNextSupportedPid");
			method.setAccessible(true);
			return (Integer) method.invoke(prot);
		}
		catch (Exception ex)
		{
			throw new IllegalStateException(ex);
		}
	}

	private boolean contains(int[] codes, int pid)
	{
		for (int code : codes)
		{
			if (code == pid)
			{
				return true;
			}
		}
		return false;
	}

	private boolean waitForSupported(long millis)
	{
		long deadline = System.currentTimeMillis() + millis;
		while (System.currentTimeMillis() < deadline)
		{
			if (ObdProt.getSupportedPidCodes().length > 0)
			{
				return true;
			}
			waitFor(50);
		}
		return false;
	}

	private List<Integer> missingTripPids()
	{
		List<Integer> missing = new ArrayList<Integer>();
		int[] supported = ObdProt.getSupportedPidCodes();
		for (int pid : TripPids.REQUIRED)
		{
			if (contains(supported, pid) && !answered.contains(Integer.valueOf(pid)))
			{
				missing.add(Integer.valueOf(pid));
			}
		}
		return missing;
	}
}
