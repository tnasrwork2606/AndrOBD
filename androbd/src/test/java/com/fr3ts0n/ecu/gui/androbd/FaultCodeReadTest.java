package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.Before;
import org.junit.Test;

/**
 * The live data decision against the real protocol class, the way the adapter
 * behaves on the car: a service keeps its number after the last answer, the
 * command queue can be empty while the last answer is still on its way, and the
 * screens which read values never fill that queue at all.
 */
public class FaultCodeReadTest
{
	private ElmProt prot;
	private FakeAdapter adapter;
	private ServiceSupervisor supervisor;
	private long now;

	@Before
	public void freshProtocol()
	{
		PollPlanner.setEnabled(false);
		prot = new ElmProt();
		prot.reset();
		adapter = new FakeAdapter(prot);
		supervisor = new ServiceSupervisor();
		// the app remembers the setup from the status event, so the test does too
		prot.addPropertyChangeListener(new AdapterSetupWatcher(supervisor));
		now = 1_000_000L;
		connect();
	}

	/** the adapter setup, which is what makes the live data return later */
	private void connect()
	{
		adapter.clear();
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		adapter.pump(40);
		// the adapter answers everything it was asked, so the line is free when the
		// test switches the service: one request at a time, and each one answered
		for (int i = 0; i < 40 && adapter.pending() > 0; i++)
		{
			adapter.pump(1);
		}
		assertEquals(ElmProt.STAT.ECU_DETECTED, prot.getStatus());
	}

	/** the adapter sends the answer line first, then the prompt */
	private void answer(String dataLine)
	{
		prot.handleTelegram(dataLine.toCharArray());
		prot.handleTelegram(">".toCharArray());
	}

	private ServiceSupervisor.Step step(boolean tripOpen)
	{
		return supervisor.update(prot.getService(), !ObdProt.isBusy(), ObdProt.isAnswerComplete(),
			prot.getStatus() == ElmProt.STAT.ECU_DETECTED, ObdProt.getLastLiveAnswerMs(), true,
			tripOpen, now);
	}

	@Test
	public void theProtocolKeepsTheServiceNumberAfterTheCodes()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		assertTrue("the requests are queued", ObdProt.isBusy());

		// the requests are 0A, 07 and 03, one answer and prompt each
		answer("4A000000000000");
		answer("47000000000000");
		answer("43013300000000");

		assertFalse("the queue is empty", ObdProt.isBusy());
		assertEquals("the service number stays set", ObdProt.OBD_SVC_READ_CODES, prot.getService());
	}

	@Test
	public void anEmptyQueueIsNotTheEndBeforeTheLastAnswerArrives()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		answer("4A000000000000");
		answer("47000000000000");
		// the third prompt sends 03, so the queue is empty but its answer is missing
		answer("00000000000000");

		assertFalse(ObdProt.isBusy());
		assertFalse("the last command is not answered yet", ObdProt.isAnswerComplete());
		ServiceSupervisor.Step step = step(true);
		assertTrue("so the trip waits", step.pause);
		assertFalse("and live data stays away", step.startLiveData);
	}

	@Test
	public void theCodesAreOverWhenTheLastAnswerArrived()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		answer("4A000000000000");
		answer("47000000000000");
		answer("00000000000000");
		answer("43013300000000");

		assertFalse(ObdProt.isBusy());
		assertTrue(ObdProt.isAnswerComplete());
		ServiceSupervisor.Step step = step(true);
		assertFalse(step.pause);
		assertTrue("live data comes back", step.startLiveData);
	}

	@Test
	public void theTripGoesOnAfterTheCodesAreRead()
	{
		TripLogic logic = new TripLogic();
		final boolean[] ended = {false};
		logic.setListener(new TripLogic.Listener()
		{
			@Override
			public void onTripStarted(long timestampMs)
			{
			}

			@Override
			public void onTripEnded(long timestampMs, String reason)
			{
				ended[0] = true;
			}
		});
		logic.onRpm(820.0, 1000L);

		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		now += 2000L;
		logic.setPaused(step(true).pause, now);

		answer("4A000000000000");
		answer("47000000000000");
		answer("00000000000000");
		answer("43013300000000");

		now += 1000L;
		ServiceSupervisor.Step step = step(true);
		logic.setPaused(step.pause, now);
		// live data is back: the readings continue where they stopped
		logic.onRpm(820.0, now);
		logic.tick(now);

		assertTrue(step.startLiveData);
		assertFalse(logic.isPaused());
		assertTrue(logic.isRecording());
		assertFalse(ended[0]);
	}

	@Test
	public void theTripEndsWhenTheAdapterIsLostDuringTheReading()
	{
		TripLogic logic = new TripLogic();
		final String[] reason = {null};
		logic.setListener(new TripLogic.Listener()
		{
			@Override
			public void onTripStarted(long timestampMs)
			{
			}

			@Override
			public void onTripEnded(long timestampMs, String endedReason)
			{
				reason[0] = endedReason;
			}
		});
		logic.onRpm(820.0, 1000L);

		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		now += 2000L;
		logic.setPaused(step(true).pause, now);
		logic.onConnection(false, now);

		logic.tick(now + TripLogic.END_GRACE_MS + 1L);

		assertFalse(logic.isRecording());
		assertEquals(TripLogic.REASON_CONNECTION_LOST, reason[0]);
	}

	@Test
	public void freezeFrameNeverFillsTheQueueAndEndsAfterTenSecondsOfQuiet()
	{
		/* His K8 follow-up: the queue part is unchanged - this service queues
		   nothing. The screen no longer stays for ever without a trip: it gives the
		   live data back ten seconds after its last new value. */
		prot.setService(ObdProt.OBD_SVC_FREEZEFRAME, true);
		assertFalse("this service queues nothing", ObdProt.isBusy());

		ServiceSupervisor.Step step = step(false);
		assertTrue("the trip waits while the screen is open", step.pause);
		assertFalse(step.startLiveData);

		now += ServiceSupervisor.PAGE_QUIET_MS;
		step = step(false);
		assertTrue("ten seconds without a new value", step.startLiveData);
	}

	/**
	 * Drop the requests this test pushed while nothing answered. On the car the poll
	 * plan asks for one item at a time, so a queue never piles up there.
	 */
	private void forgetQueue()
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
		ObdProt.clearOutstandingCommand();
	}

	@Test
	public void vehicleInfoAndTestControlAreTreatedTheSame()
	{
		prot.setService(ObdProt.OBD_SVC_VEH_INFO, true);
		assertFalse(ObdProt.isBusy());
		assertFalse(step(true).startLiveData);
		now += LiveDataPolicy.OTHER_SERVICE_LIMIT_MS;
		assertTrue("a running trip may take it away after the limit", step(true).startLiveData);

		// the vehicle info screen is closed: its requests are behind us, so the line
		// is free for the next service, as it is on the car
		forgetQueue();
		prot.setService(ObdProt.OBD_SVC_CTRL_MODE, true);
		assertFalse(ObdProt.isBusy());
		ServiceSupervisor.Step ctrl = step(true);
		assertFalse("test control is not taken while it reads (service "
			+ prot.getService() + ", pause " + ctrl.pause + ")", ctrl.startLiveData);
		now += LiveDataPolicy.OTHER_SERVICE_LIMIT_MS;
		assertTrue(step(true).startLiveData);
	}
}
