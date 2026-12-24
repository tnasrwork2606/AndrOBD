package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Changing the service while a live request is on the line.
 * <p>
 * This is the trigger the review reproduced on 225e08b4: live data is running,
 * the driver opens the fault codes screen, and the request of the codes goes out
 * while the live request is still unanswered. On b9 that ended in a request sent
 * again and again, and going back to live data did not recover it.
 * <p>
 * Every moment of a request is covered, for the three reading screens and for a
 * switch which comes back within 300 ms: the reading finishes, live data comes back
 * within ten seconds, and there is never more than one command on the line.
 */
public class ServiceSwitchTest
{
	/** the moments of a request the switch is placed at */
	private static final int MOMENTS = 20;

	private ElmProt prot;
	private FakeAdapter adapter;
	private ServiceSupervisor supervisor;
	private long now;

	@Before
	public void setUp()
	{
		com.fr3ts0n.ecu.prot.obd.PollPlanner.setEnabled(false);
		ObdProt.setPidDataListener(null);
		prot = new ElmProt();
		prot.reset();
		adapter = new FakeAdapter(prot);
		supervisor = new ServiceSupervisor();
		now = 1_000_000L;
	}

	@After
	public void tearDown()
	{
		ObdProt.setPidDataListener(null);
	}

	private void connect()
	{
		adapter.clear();
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		adapter.pump(40);
		assertEquals("the setup finished and the ECU was found",
			ElmProt.STAT.ECU_DETECTED, prot.getStatus());
	}

	private void tick()
	{
		now += 1000L;
		supervisor.update(prot.getService(), !ObdProt.isBusy(), ObdProt.isAnswerComplete(),
			true, ObdProt.getLastLiveAnswerMs(), true, true, now);
	}

	/** a live request on the line, unanswered, at the moment the switch happens */
	private void liveRequestOnTheLine()
	{
		adapter.clear();
		adapter.answer("010D", "410D50");
		prot.sendTelegram("010D".toCharArray());
		assertTrue("the live request is on the line", adapter.pending() > 0);
		assertTrue("and never more than one", adapter.pending() <= 1);
	}

	/**
	 * @param service the service the driver's screen asks for
	 * @param answerFirst true when the live answer arrives before the switch, which
	 *                    is the other side of the same request
	 */
	private void switchTo(int service, boolean answerFirst)
	{
		if (answerFirst)
		{
			adapter.pump(1);
		}
		prot.setService(service, true);
		assertTrue("never more than one command on the line, was " + adapter.pending(),
			adapter.pending() <= 1);
		// whatever the old request was, its answer arrives late and must be harmless
		adapter.pump(3);
		assertTrue("still one at most, was " + adapter.pending(), adapter.pending() <= 1);
	}

	/** @return true when live data is running again inside ten seconds */
	private boolean backToLiveData()
	{
		// the screen closes: the app asks for live data again, as MainActivity does
		prot.setService(ObdProt.OBD_SVC_DATA, true);
		for (int second = 0; second < 10; second++)
		{
			adapter.answer("010D", "410D50");
			adapter.pump(4);
			assertTrue("never more than one command on the line, was " + adapter.pending(),
				adapter.pending() <= 1);
			tick();
			if (prot.getService() == ObdProt.OBD_SVC_DATA && !ObdProt.isBusy())
			{
				return true;
			}
		}
		return prot.getService() == ObdProt.OBD_SVC_DATA;
	}

	private void switchAtEveryMoment(int service, String screen)
	{
		for (int moment = 0; moment < MOMENTS; moment++)
		{
			setUp();
			connect();
			adapter.answer("010C", "410C1B5C");
			prot.sendTelegram("010C".toCharArray());
			adapter.pump(2);
			prot.setService(ObdProt.OBD_SVC_DATA, true);
			tick();

			boolean answerFirst = (moment % 2) == 0;
			liveRequestOnTheLine();
			switchTo(service, answerFirst);

			assertTrue(screen + ", moment " + moment + ": live data comes back",
				backToLiveData());
			assertFalse(screen + ", moment " + moment + ": nothing is left on the line",
				adapter.pending() > 1);
		}
	}

	@Test
	public void liveDataToFaultCodesAndBack()
	{
		switchAtEveryMoment(ObdProt.OBD_SVC_READ_CODES, "codes");
	}

	@Test
	public void liveDataToFreezeFrameAndBack()
	{
		switchAtEveryMoment(ObdProt.OBD_SVC_FREEZEFRAME, "freeze frame");
	}

	@Test
	public void liveDataToVehicleInfoAndBack()
	{
		switchAtEveryMoment(ObdProt.OBD_SVC_VEH_INFO, "vehicle info");
	}

	@Test
	public void liveDataToCodesAndBackWithinThreeHundredMilliseconds()
	{
		for (int moment = 0; moment < MOMENTS; moment++)
		{
			setUp();
			connect();
			prot.setService(ObdProt.OBD_SVC_DATA, true);
			tick();
			liveRequestOnTheLine();
			prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
			// the driver closes the codes screen at once
			now += 300L;
			prot.setService(ObdProt.OBD_SVC_DATA, true);
			adapter.pump(4);
			assertTrue("moment " + moment + ": never more than one command, was "
					+ adapter.pending(), adapter.pending() <= 1);
			assertTrue("moment " + moment + ": live data comes back", backToLiveData());
		}
	}

	@Test
	public void theServiceSetInsideTheStatusEventIsSentOnce()
	{
		// the exact order of the run he described: the ECU detected event arrives, a
		// listener asks for live data from inside that event, and the prompt handler
		// which is running at that moment carries on with the new service number
		final int[] switches = {0};
		prot.addPropertyChangeListener(new java.beans.PropertyChangeListener()
		{
			@Override
			public void propertyChange(java.beans.PropertyChangeEvent event)
			{
				if (ElmProt.PROP_STATUS.equals(event.getPropertyName())
					&& event.getNewValue() == ElmProt.STAT.ECU_DETECTED)
				{
					switches[0]++;
					prot.setService(ObdProt.OBD_SVC_DATA, true);
				}
			}
		});

		adapter.clear();
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		for (int step = 0; step < 60; step++)
		{
			assertTrue("never more than one command on the line, was " + adapter.pending(),
				adapter.pending() <= 1);
			if (adapter.pump() == null)
			{
				break;
			}
		}

		assertEquals("the last service was asked for once", 1, switches[0]);
		assertTrue("and nothing extra was left on the line, was " + adapter.pending(),
			adapter.pending() <= 1);
		assertTrue("the link connected",
			prot.getStatus() == ElmProt.STAT.ECU_DETECTED
				|| prot.getStatus() == ElmProt.STAT.CONNECTED);
	}
}
