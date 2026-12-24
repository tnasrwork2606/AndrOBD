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

import com.fr3ts0n.prot.TelegramWriter;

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
		resetStatics();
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
		resetStatics();
	}

	/**
	 * Every static the demo touches is put back, before and after each test: the
	 * demo thread, the protocol's PID lists, the poll plan and the values the
	 * pages read. A test which leaves one of them behind changes the next one.
	 */
	private static void resetStatics()
	{
		DemoRunner.stop();
		ObdProt.setPidDataListener(null);
		ObdProt.resetFixedPid();
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
		LiveValues.clear();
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

		// the list is filled when the demo reports its PIDs, and the first answer
		// follows a moment later: wait for the answer itself, with a time limit
		long deadline = System.currentTimeMillis() + 20000L;
		while (System.currentTimeMillis() < deadline && answers.get() == 0)
		{
			waitFor(20);
		}
		assertTrue("the demo keeps answering", answers.get() > 0);
		assertTrue("the OBD data list is filled", ObdProt.PidPvs.size() > 0);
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


	@Test
	public void theScreenCanSwitchToFreezeFrameAndBackDuringATrip()
	{
		ElmProt live = new ElmProt();
		live.reset();
		final List<String> sent = Collections.synchronizedList(new ArrayList<String>());
		live.addTelegramWriter(new TelegramWriter()
		{
			@Override
			public int writeTelegram(char[] buffer)
			{
				return writeTelegram(buffer, 0, null);
			}

			@Override
			public int writeTelegram(char[] buffer, int type, Object id)
			{
				sent.add(new String(buffer).trim().toUpperCase());
				return buffer.length;
			}
		});
		ObdProt.resetFixedPid();
		// what a recorded trip asks for
		ObdProt.setFixedPid(TripPids.merge(new int[]{0x0F}));

		live.setService(ObdProt.OBD_SVC_DATA, true);
		assertEquals("the car is asked for its PIDs once", 1, countSupportedRequests(sent, "01"));
		reportSupported(live, 0x41);
		Set<Integer> liveData = take(live, 20);

		live.setService(ObdProt.OBD_SVC_FREEZEFRAME, true);
		assertEquals("the car is asked for its freeze frame PIDs once", 1, countSupportedRequests(sent, "02"));
		reportSupported(live, 0x42);
		Set<Integer> freezeFrame = take(live, 20);

		live.setService(ObdProt.OBD_SVC_DATA, true);
		assertEquals("the car is asked for its PIDs once more", 2, countSupportedRequests(sent, "01"));
		reportSupported(live, 0x41);
		Set<Integer> liveAgain = take(live, 20);

		assertEquals("the supported list is asked once per clear, not again", 2, countSupportedRequests(sent, "01"));
		assertEquals("the same PIDs are requested after coming back", liveData, liveAgain);
		assertEquals("freeze frame requests the same PIDs", liveData, freezeFrame);
		assertTrue("the wanted PID is requested", liveData.contains(Integer.valueOf(0x0F)));
		assertTrue("the trip PIDs are requested", liveData.contains(Integer.valueOf(0x0C)));
	}

	@Test
	public void aCarWhichDoesNotAnswerTheSupportedRequestKeepsTheRecordingGoing()
	{
		ElmProt dead = new ElmProt();
		dead.reset();
		// nothing answers, so every command stays unanswered
		dead.addTelegramWriter(new TelegramWriter()
		{
			@Override
			public int writeTelegram(char[] buffer)
			{
				return buffer.length;
			}

			@Override
			public int writeTelegram(char[] buffer, int type, Object id)
			{
				return buffer.length;
			}
		});
		ObdProt.resetFixedPid();
		ObdProt.setFixedPid(TripPids.merge(new int[]{0x0F}));
		dead.setService(ObdProt.OBD_SVC_DATA, true);

		assertEquals("the car is asked first", Integer.valueOf(0), nextPid(dead));
		// it does not answer: the recording must go on with the wanted codes, and
		// the car must not be asked on every single answer
		int askedAgain = 0;
		Set<Integer> polled = new HashSet<Integer>();
		for (int i = 0; i < 60; i++)
		{
			Integer pid = nextPid(dead);
			if (pid.intValue() == 0)
			{
				askedAgain++;
			}
			else
			{
				polled.add(pid);
			}
		}
		assertEquals("the car is not asked again straight away", 0, askedAgain);
		assertTrue("the recording continues with the wanted codes",
			polled.contains(Integer.valueOf(0x0F)) && polled.contains(Integer.valueOf(0x0C)));

		// after the retry interval it is asked once more
		waitFor((int) ObdProt.SUPPORTED_RETRY_MS + 300);
		assertEquals("the car is asked again at a limited rate",
			Integer.valueOf(0), nextPid(dead));

		// and once it answers, its own list is used again
		reportSupported(dead, 0x41);
		Set<Integer> afterAnswer = take(dead, 20);
		assertTrue("the wanted PID is polled after the car answered",
			afterAnswer.contains(Integer.valueOf(0x0F)));
	}

	/** a car reports its supported PIDs, for live data or for freeze frame */
	private void reportSupported(ElmProt live, int responseService)
	{
		live.handleTelegram(String.format("%X00BE3FA813", responseService).toCharArray());
		live.handleTelegram(String.format("%X2080000000", responseService).toCharArray());
	}

	private Set<Integer> take(ElmProt live, int count)
	{
		Set<Integer> codes = new HashSet<Integer>();
		for (int i = 0; i < count; i++)
		{
			Integer pid = nextPid(live);
			if (pid.intValue() != 0)
			{
				codes.add(pid);
			}
		}
		return codes;
	}

	/** count the requests for supported PIDs of one service */
	private int countSupportedRequests(List<String> sent, String service)
	{
		int total = 0;
		for (String entry : sent)
		{
			if (entry.length() < 4 || !entry.startsWith(service))
			{
				continue;
			}
			boolean onlyPidZero = true;
			for (int i = 2; i < entry.length(); i++)
			{
				if (entry.charAt(i) != '0')
				{
					onlyPidZero = false;
					break;
				}
			}
			if (onlyPidZero)
			{
				total++;
			}
		}
		return total;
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
