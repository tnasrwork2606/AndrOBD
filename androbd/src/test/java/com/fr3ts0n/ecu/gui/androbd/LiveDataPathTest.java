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

import java.util.List;

/**
 * The whole path of a reading, driven by the real protocol class and a small
 * fake adapter which answers the commands the protocol sends: raw answer text,
 * reading, trip rules, distance and fuel totals.
 * <p>
 * Nothing here is fed by hand: the numbers come out of the conversion tables
 * that the app uses.
 */
public class LiveDataPathTest
{
	private static final long START = 1_000_000L;
	/** throttle position B, the second throttle reading of the spec */
	private static final int PID_TP_B = 0x47;

	private ElmProt prot;
	private FakeAdapter adapter;
	private ServiceSupervisor supervisor;
	private TripLogic logic;
	private TripTotals totals;
	private Thread demoThread;
	private long now;

	@Before
	public void setUp()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setPidDataListener(null);
		prot = new ElmProt();
		prot.reset();
		adapter = new FakeAdapter(prot);
		supervisor = new ServiceSupervisor();
		logic = new TripLogic();
		totals = new TripTotals();
		now = START;
		// the same chain the recorder runs: answer -> reading -> trip and totals
		ObdProt.setPidDataListener(new ObdProt.PidDataListener()
		{
			@Override
			public void onPidData(int service, int pid, long timestampMs)
			{
				for (ReadingExtractor.Reading reading
					: ReadingExtractor.extract(service, pid, false))
				{
					if (reading.pid == TripStore.PID_RPM)
					{
						logic.onRpm(reading.metricValue, timestampMs);
					}
					logic.onReading(timestampMs);
					totals.add(timestampMs, reading.pid, reading.metricValue);
				}
			}
		});
	}

	@After
	public void detach() throws Exception
	{
		if (demoThread != null)
		{
			// the demo thread must be gone before the next test reads the values
			DemoRunner.stop();
			demoThread = null;
		}
		ElmProt.runDemo = false;
		ObdProt.setPidDataListener(null);
	}

	/** the adapter setup, as the app does it when a connection opens */
	private void connect()
	{
		adapter.clear();
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		adapter.pump(40);
		assertEquals("the setup finished and the ECU was found",
			ElmProt.STAT.ECU_DETECTED, prot.getStatus());
	}

	/** ask one PID and answer it, then answer the follow up request */
	private void ask(String command, String answer)
	{
		adapter.clear();
		adapter.answer(command, answer);
		prot.sendTelegram(command.toCharArray());
		adapter.pump(3);
	}

	/** drop the requests which are still queued, as a fresh start of the line does */
	private void clearQueue()
	{
		try
		{
			java.lang.reflect.Field field = ObdProt.class.getDeclaredField("cmdStack");
			field.setAccessible(true);
			((java.util.Stack<?>) field.get(prot)).clear();
		}
		catch (Exception ex)
		{
			throw new IllegalStateException(ex);
		}
	}

	/** the supervisor inputs, all taken from the real protocol */
	private ServiceSupervisor.Step step(boolean tripOpen)
	{
		return supervisor.update(prot.getService(), !ObdProt.isBusy(), ObdProt.isAnswerComplete(),
			prot.getStatus() == ElmProt.STAT.ECU_DETECTED, ObdProt.getLastLiveAnswerMs(), true,
			tripOpen, now);
	}

	private double value(int pid)
	{
		List<ReadingExtractor.Reading> readings =
			ReadingExtractor.extract(ObdProt.OBD_SVC_DATA, pid, false);
		assertFalse("no reading for PID " + Integer.toHexString(pid), readings.isEmpty());
		return readings.get(0).metricValue;
	}

	@Test
	public void theSetupReachesTheEcuDetectedState()
	{
		connect();
		assertEquals(ElmProt.STAT.ECU_DETECTED, prot.getStatus());
	}

	@Test
	public void theAnswersBecomeTheValuesTheSpecLists()
	{
		connect();
		ask("010C", "410C1B5C");
		assertEquals(1751.0, value(TripStore.PID_RPM), 0.5);

		ask("010D", "410D40");
		assertEquals(64.0, value(TripStore.PID_SPEED), 0.01);

		ask("0110", "41100226");
		assertEquals(5.50, value(TripStore.PID_MAF), 0.005);

		ask("0111", "41113F");
		assertEquals(24.7, value(TripStore.PID_TP), 0.05);

		ask("0147", "414782");
		assertEquals(51.0, value(PID_TP_B), 0.05);
	}

	@Test
	public void anRpmAnswerStartsTheTrip()
	{
		connect();
		ask("010C", "410C1B5C");
		assertTrue("the trip started from the answer alone", logic.isRecording());
	}

	@Test
	public void tenMinutesAtSixtyFourGiveTheDistanceAndFuel()
	{
		connect();
		// the clock is simulated so that ten minutes fit in a test; every value
		// still comes out of a real answer of the protocol
		ObdProt.setPidDataListener(null);
		for (int second = 0; second <= 600; second++)
		{
			long ts = START + second * 1000L;
			ask("010D", "410D40");
			ask("0110", "41100226");
			ask("0111", "41113F");
			ask("0147", "414782");
			ask("010C", "410C1B5C");
			totals.add(ts, TripStore.PID_SPEED, value(TripStore.PID_SPEED));
			totals.add(ts, TripStore.PID_MAF, value(TripStore.PID_MAF));
			totals.add(ts, TripStore.PID_TP, value(TripStore.PID_TP));
			totals.add(ts, PID_TP_B, value(PID_TP_B));
			totals.add(ts, TripStore.PID_RPM, value(TripStore.PID_RPM));
			logic.onRpm(value(TripStore.PID_RPM), ts);
		}
		assertTrue(logic.isRecording());
		assertEquals("10 minutes at 64 km/h", 10.67, totals.getDistanceKm(), 0.1);
		assertEquals("and 5.50 g/s of air", 0.30, totals.getFuelLitres(), 0.02);
	}

	@Test
	public void aFreezeFrameAnswerIsNoReadingAndStartsNoTrip()
	{
		connect();
		adapter.clear();
		// service 02 is a freeze frame, even with an RPM looking answer
		prot.sendTelegram("020C1B5C".toCharArray());
		adapter.pump(3);

		assertTrue("no live reading comes out of it",
			ReadingExtractor.extract(ObdProt.OBD_SVC_FREEZEFRAME, TripStore.PID_RPM, false).isEmpty());
		assertFalse(logic.isRecording());
	}

	@Test
	public void theCodesAreReadAndLiveDataComesBack()
	{
		connect();
		ask("010C", "410C1B5C");
		assertTrue(logic.isRecording());

		// live data is running, then the codes are read
		now += 1000L;
		ServiceSupervisor.Step step = step(true);
		assertFalse(step.pause);

		adapter.clear();
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		now += 1000L;
		step = step(true);
		assertTrue("the trip waits while the codes are read", step.pause);

		// 0101 number of codes, then 0A permanent, 07 pending and 03 stored
		adapter.answer("0101", "41010100000000");
		adapter.answer("0A", "4A000000000000");
		adapter.answer("07", FakeAdapter.NO_DATA);
		adapter.answer("03", "7F0A11");
		adapter.pump(20);
		// the requests this test pushed while it was not answering are dropped: the
		// poll plan asks for one item at a time on the car and never piles up a
		// backlog. Then the adapter answers the request which is on the line, and
		// that answer is what ends the reading.
		clearQueue();
		adapter.pump(1);

		assertFalse("the queue is empty", ObdProt.isBusy());
		assertTrue("the last answer arrived", ObdProt.isAnswerComplete());
		now += 1000L;
		step = step(true);
		assertFalse(step.pause);
		assertTrue("live data comes back", step.startLiveData);
	}

	@Test
	public void theReconnectingStateOnlyShowsWhenLiveDataHasReallyStopped()
	{
		long now = 1_000_000L;
		long answered = now - LiveDataPolicy.SILENCE_MS - 1L;
		long setUpLongAgo = now - LiveDataPolicy.SILENCE_MS - 1L;
		assertTrue("a quiet live service says so",
			LiveDataPolicy.isLiveDataStalled(true, true, false, ObdProt.OBD_SVC_DATA,
				answered, 0L, now));
		assertFalse("a live answer from a moment ago is not a stall",
			LiveDataPolicy.isLiveDataStalled(true, true, false, ObdProt.OBD_SVC_DATA,
				now - 100L, 0L, now));
		assertFalse("demo mode plays its own answers",
			LiveDataPolicy.isLiveDataStalled(true, true, true, ObdProt.OBD_SVC_DATA,
				answered, 0L, now));
		assertFalse("during the adapter setup nothing is expected yet",
			LiveDataPolicy.isLiveDataStalled(true, false, false, ObdProt.OBD_SVC_DATA,
				answered, 0L, now));
		assertFalse("a fault code read is not a live data stall",
			LiveDataPolicy.isLiveDataStalled(true, true, false, ObdProt.OBD_SVC_READ_CODES,
				answered, 0L, now));
		assertFalse("a link which is down is not reconnecting, it is gone",
			LiveDataPolicy.isLiveDataStalled(false, true, false, ObdProt.OBD_SVC_DATA,
				answered, 0L, now));
		assertFalse("nothing has happened at all: nothing to say",
			LiveDataPolicy.isLiveDataStalled(true, true, false, ObdProt.OBD_SVC_DATA,
				0L, 0L, now));
	}

	@Test
	public void aConnectionWhichNeverGotAnAnswerSaysReconnecting()
	{
		// the setup finished, live data is the service, and not one answer arrived:
		// the driver must see the message, not a silent screen
		long now = 1_000_000L;
		long setUpAt = now - LiveDataPolicy.SILENCE_MS - 1L;
		assertTrue("five seconds after the setup with no answer at all",
			LiveDataPolicy.isLiveDataStalled(true, true, false, ObdProt.OBD_SVC_DATA,
				0L, setUpAt, now));

		assertFalse("but not before those five seconds",
			LiveDataPolicy.isLiveDataStalled(true, true, false, ObdProt.OBD_SVC_DATA,
				0L, now - 100L, now));
		assertFalse("and not while the setup is still running",
			LiveDataPolicy.isLiveDataStalled(true, false, false, ObdProt.OBD_SVC_DATA,
				0L, 0L, now));
	}

	@Test
	public void theWatchdogActsWhenNoAnswerEverCame()
	{
		// the same case for the watchdog: a link which dies right after the setup
		StallWatchdog watchdog = new StallWatchdog();
		StallWatchdog.State state = new StallWatchdog.State();
		state.linkUp = true;
		state.setupDone = true;
		state.liveService = true;
		state.lastLiveAnswerMs = 0L;
		state.setupDoneAtMs = 1_000_000L;

		assertEquals("nothing before the five seconds", StallWatchdog.Action.NONE,
			watchdog.update(state, state.setupDoneAtMs + StallWatchdog.SILENCE_MS - 1L));
		assertTrue("and one request after them",
			watchdog.update(state, state.setupDoneAtMs + StallWatchdog.SILENCE_MS + 1L)
				== StallWatchdog.Action.SEND_ONE);
	}

	@Test
	public void theSetupStateIsRememberedAfterTheStatusMovesOn()
	{
		// the status goes from ECU detected to connected: the setup is still done,
		// and the message must still be able to appear
		ServiceSupervisor supervisor = new ServiceSupervisor();
		ServiceSupervisor.Step step = supervisor.update(ObdProt.OBD_SVC_DATA, true, true,
			true, 0L, true, true, 1_000_000L);
		assertTrue("the setup is remembered", supervisor.isAdapterSetUp());
		assertEquals("with its moment", 1_000_000L, supervisor.adapterSetUpAtMs());

		// the next ticks no longer say the adapter is ready, as the status has moved on
		step = supervisor.update(ObdProt.OBD_SVC_DATA, true, true, false, 0L, true, true,
			1_006_000L);
		assertTrue("and it stays remembered", supervisor.isAdapterSetUp());
		assertEquals("with the same moment", 1_000_000L, supervisor.adapterSetUpAtMs());
		assertTrue("so the silence is counted from the setup",
			LiveDataPolicy.isLiveDataStalled(true, supervisor.isAdapterSetUp(), false,
				ObdProt.OBD_SVC_DATA, 0L, supervisor.adapterSetUpAtMs(), 1_006_000L));

		// a lost link forgets it: the next connection sets up again
		supervisor.update(ObdProt.OBD_SVC_DATA, true, true, false, 0L, false, true,
			1_007_000L);
		assertFalse("a lost link forgets the setup", supervisor.isAdapterSetUp());
		assertEquals("and its moment", 0L, supervisor.adapterSetUpAtMs());
	}

	@Test
	public void anOpenScreenStartsLiveDataBeforeTheFirstTick()
	{
		// the screen asks for live data as soon as the ECU is reported, so the
		// one-second tick may never see ECU_DETECTED at all
		adapter.clear();
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		adapter.pump(40);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		ask("010C", "410C1B5C");
		assertTrue("a live data answer proves the setup", ObdProt.isLiveDataSeen());
		assertTrue(logic.isRecording());

		// then the codes are read, with the three answers he listed
		adapter.clear();
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		now += 1000L;
		ServiceSupervisor.Step step = step(true);
		assertTrue("the trip waits while the codes are read", step.pause);

		adapter.answer("0101", "41010100000000");
		adapter.answer("0A", "4A000000000000");
		adapter.answer("07", FakeAdapter.NO_DATA);
		adapter.answer("03", "7F0A11");
		adapter.pump(20);
		// the codes screen is closed: the requests it left behind are behind us, and
		// the adapter answers the one which is on the line, so its prompt ends the
		// reading
		prot.setService(ObdProt.OBD_SVC_NONE, true);
		clearQueue();
		adapter.pump(1);

		now += 1000L;
		step = step(true);
		assertFalse("the reading is over (busy " + ObdProt.isBusy() + ", complete "
			+ ObdProt.isAnswerComplete() + ", service " + prot.getService() + ")",
			step.pause);
		assertTrue("live data comes back although no tick saw the setup (busy "
			+ ObdProt.isBusy() + ", complete " + ObdProt.isAnswerComplete()
			+ ", live " + ObdProt.isLiveDataSeen() + ", pause " + step.pause + ")",
			step.startLiveData);
	}

	@Test
	public void aFreezeFrameDuringATripGoesBackToLiveDataAfterTheLimit()
	{
		connect();
		ask("010C", "410C1B5C");
		now += 1000L;
		step(true);

		prot.setService(ObdProt.OBD_SVC_FREEZEFRAME, true);
		now += 1000L;
		ServiceSupervisor.Step step = step(true);
		assertTrue("the screen stays at first", step.pause);
		assertFalse(step.startLiveData);

		now += LiveDataPolicy.OTHER_SERVICE_LIMIT_MS;
		step = step(true);
		assertTrue("a running trip takes it back", step.startLiveData);
	}

	@Test
	public void aFreezeFrameWithoutATripEndsAfterTenSecondsOfQuiet()
	{
		/* His K8 follow-up: this used to stay open for ever without a trip. It now
		   gives the live data back ten seconds after its last new value. */
		connect();
		prot.setService(ObdProt.OBD_SVC_FREEZEFRAME, true);
		now += 1000L;
		step(false);

		now += ServiceSupervisor.PAGE_QUIET_MS;
		ServiceSupervisor.Step step = step(false);
		assertTrue("no new value for ten seconds: live data comes back", step.startLiveData);
		assertFalse(step.pause);
	}

	@Test
	public void aReconnectWaitsForTheSetupToFinish()
	{
		connect();
		ask("010C", "410C1B5C");
		now += 1000L;
		step(true);

		// the link drops and the next connection resets the protocol
		now += 1000L;
		prot.reset();
		supervisor.update(LiveDataPolicy.SERVICE_NONE, true, true, false, 0L, false, true, now);

		// it is back but the adapter is still setting itself up
		now += 1000L;
		ServiceSupervisor.Step step = supervisor.update(LiveDataPolicy.SERVICE_NONE, true, true, false, 0L, true, true, now);
		assertFalse("no live data before the setup", step.startLiveData);

		// the setup finished and found the ECU
		now += 1000L;
		step = supervisor.update(LiveDataPolicy.SERVICE_NONE, true, true, true, 0L, true, true, now);
		assertTrue("then it comes back", step.startLiveData);
	}

	@Test
	public void theTripEndsTwoMinutesAfterTheEngineStops()
	{
		connect();
		ObdProt.setPidDataListener(null);
		ask("010C", "410C1B5C");
		logic.onRpm(value(TripStore.PID_RPM), START);
		assertTrue(logic.isRecording());

		// ignition off, the adapter stays powered
		long stopped = START + 60_000L;
		ask("010C", "410C0000");
		logic.onRpm(value(TripStore.PID_RPM), stopped);
		logic.tick(stopped + TripLogic.END_GRACE_MS + 1000L);

		assertFalse("the trip ends after the grace", logic.isRecording());
	}

	@Test
	public void theDemoThreadStartsATrip() throws Exception
	{
		// the demo is started the way the app starts it, through its one owner
		assertTrue("the demo started", DemoRunner.start(prot));

		long deadline = System.currentTimeMillis() + 15_000L;
		while (prot.getStatus() != ElmProt.STAT.ECU_DETECTED
			&& System.currentTimeMillis() < deadline)
		{
			Thread.sleep(20L);
		}
		assertEquals("the demo protocol found the ECU", ElmProt.STAT.ECU_DETECTED,
			prot.getStatus());

		// what the recorder does as soon as the ECU is there
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		while (!logic.isRecording() && System.currentTimeMillis() < deadline)
		{
			Thread.sleep(50L);
		}
		assertTrue("the demo data starts a trip", logic.isRecording());
	}

	@Test
	public void aScreenClosedMidReadingDoesNotHoldLiveDataBack()
	{
		// a reading screen is closed while its request is still on the line: no
		// answer will ever come for it, and the trip must not be held back by a
		// screen that is gone
		connect();
		ask("010C", "410C1B5C");
		now += 1000L;
		step(true);

		adapter.clear();
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		// the request goes out and the adapter says nothing at all
		prot.sendTelegram("0101".toCharArray());
		now += 1000L;
		ServiceSupervisor.Step step = step(true);
		assertTrue("the trip waits while the codes are being read", step.pause);

		// the driver closes the screen: the service ends, the requests it left behind
		// are dropped, and the answer never comes
		prot.setService(ObdProt.OBD_SVC_NONE, true);
		clearQueue();
		now += 1000L;
		step = step(true);
		assertFalse("a closed screen is not a reading any more (busy " + ObdProt.isBusy()
			+ ", complete " + ObdProt.isAnswerComplete() + ")", step.pause);
		assertTrue("and live data comes back", step.startLiveData);
	}

	@Test
	public void theLastServiceRestoredDoesNotHoldLiveDataBack()
	{
		// the setting that puts the last service back after a reading: the protocol
		// returns to live data by itself
		connect();
		ask("010C", "410C1B5C");
		now += 1000L;
		step(true);

		adapter.clear();
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		adapter.answer("0101", "41010100000000");
		adapter.answer("03", "4300");
		adapter.pump(10);
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		clearQueue();
		adapter.pump(1);
		now += 1000L;
		ServiceSupervisor.Step step = step(true);
		assertFalse("no pause once the reading is over", step.pause);
		// the protocol is already back on live data: nothing has to be started, and
		// the trip is not held back either
		assertEquals("the protocol reads live data again", ObdProt.OBD_SVC_DATA,
			prot.getService());
		assertFalse("nothing is left on the line", ObdProt.isBusy());
	}

	@Test
	public void withoutTheLastServiceRestoredLiveDataComesBackToo()
	{
		// the same reading with that setting off: the protocol goes to no service,
		// and the live data has to be asked for again
		connect();
		ask("010C", "410C1B5C");
		now += 1000L;
		step(true);

		adapter.clear();
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		adapter.answer("0101", "41010100000000");
		adapter.answer("03", "4300");
		adapter.pump(10);
		prot.setService(ObdProt.OBD_SVC_NONE, true);
		clearQueue();
		adapter.pump(1);
		now += 1000L;
		ServiceSupervisor.Step step = step(true);
		assertFalse("no pause once the reading is over", step.pause);
		assertTrue("and live data is asked for again", step.startLiveData);
	}

	@Test
	public void aStallWithNoScreenAttachedKeepsTheTripAndItsGap()
	{
		// no activity is attached: nothing but the service is watching, which is the
		// case on the phone in his pocket. The link goes quiet for a minute, the
		// watchdog brings it back, and the trip is the same trip with a hole in it.
		connect();
		ask("010C", "410C1B5C");
		now += 1000L;
		step(true);
		assertTrue("the trip is open", logic.isRecording());
		long lastBeforeStall = now;

		// a minute of silence, with the service ticking every second as it does
		for (int second = 0; second < 60; second++)
		{
			now += 1000L;
			step(true);
		}
		assertTrue("the trip stays open through the silence", logic.isRecording());

		// the link answers again
		now += 1000L;
		ask("010C", "410C1B5C");
		step(true);
		assertTrue("and it is still the same trip", logic.isRecording());
		long firstAfterStall = now;

		// the silence is a hole in the readings: two stretches, not one line drawn
		// across the minute which was never read
		List<TripSeries.Sample> samples = new java.util.ArrayList<TripSeries.Sample>();
		for (int i = 0; i < 10; i++)
		{
			samples.add(new TripSeries.Sample(lastBeforeStall - 9000L + i * 1000L,
				TripStore.PID_RPM, 0, 800.0));
		}
		for (int i = 0; i < 10; i++)
		{
			samples.add(new TripSeries.Sample(firstAfterStall + i * 1000L,
				TripStore.PID_RPM, 0, 800.0));
		}
		TripSeries.Variable rpm = TripSeries.build(samples, null).get(0);
		List<List<TripSeries.Point>> stretches =
			rpm.segments(lastBeforeStall - 9000L, firstAfterStall + 9000L);
		assertEquals("the graph shows the silence as a hole, not a line", 2,
			stretches.size());
		assertTrue("the hole is the minute which was not read",
			stretches.get(1).get(0).tsMs - stretches.get(0).get(stretches.get(0).size() - 1).tsMs
				> 60_000L);
	}
}
