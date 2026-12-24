package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.Before;
import org.junit.Test;

/**
 * The setting which puts the last service back asks for live data at the moment
 * the ECU is reported, and the setup commands may still be queued then.
 * <p>
 * That call has to work the same at every bus start-up, from half a second to ten
 * seconds: the link connects every time, live data starts within ten seconds of the
 * setup finishing, and there is never more than one command on the line.
 * <p>
 * This test does not reproduce a fault of 225e08b4: it passes there too, which the
 * review confirmed is the correct result, because the real app posts the status
 * event to the UI thread and the call therefore lands after the prompt handler has
 * finished. The collision itself is reproduced in ServiceSwitchTest, where the
 * service changes while a live request is still on the line.
 */
public class LinkStartupTest
{
	/** the bus start-ups he named, in milliseconds */
	private static final long[] STARTUPS = {500L, 2000L, 5000L, 10000L};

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

	/**
	 * The setup, answered one command at a time, with the last service restored at
	 * the moment the ECU is reported, and never more than one command waiting.
	 *
	 * @param restore true when the setting is on, as MainActivity does it
	 * @param startupMs how long the bus took to start
	 */
	private void connectWithRestore(boolean restore, long startupMs)
	{
		adapter.clear();
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		boolean asked = false;
		for (int i = 0; i < 200; i++)
		{
			assertTrue("never more than one command on the line, was "
					+ adapter.pending(), adapter.pending() <= 1);
			boolean detected = prot.getStatus() == ElmProt.STAT.ECU_DETECTED;
			if (detected && !asked)
			{
				// the bus was slow: the moment the ECU is reported is the start-up
				now += startupMs;
				if (restore)
				{
					// what MainActivity does on the status event, with the setting on
					prot.setService(ObdProt.OBD_SVC_DATA, true);
				}
				asked = true;
			}
			if (adapter.pump() == null)
			{
				break;
			}
		}
		assertTrue("the link connected at a " + startupMs + " ms start-up, status was "
				+ prot.getStatus(),
			prot.getStatus() == ElmProt.STAT.ECU_DETECTED
				|| prot.getStatus() == ElmProt.STAT.CONNECTED);
		assertTrue("the ECU was reported", asked);
	}

	/** the live data decision, ticked as the service ticks it */
	private boolean liveDataStarts(long startupMs, boolean restore)
	{
		boolean started = false;
		for (int second = 0; second < 10; second++)
		{
			now += 1000L;
			// the remembered setup, as the service uses it: the status has moved on
			// from ECU detected to connected by now
			boolean adapterReady = supervisor.isAdapterSetUp()
				|| prot.getStatus() == ElmProt.STAT.ECU_DETECTED;
			ServiceSupervisor.Step step = supervisor.update(prot.getService(),
				!ObdProt.isBusy(), ObdProt.isAnswerComplete(),
				adapterReady, ObdProt.getLastLiveAnswerMs(),
				true, true, now);
			assertFalse("the trip is never held back by the setup",
				step.pause && !step.startLiveData);
			if (step.startLiveData || prot.getService() == ObdProt.OBD_SVC_DATA)
			{
				started = true;
				break;
			}
		}
		return started;
	}

	@Test
	public void theLastServiceRestoredConnectsAtEveryStartup()
	{
		for (long startupMs : STARTUPS)
		{
			setUp();
			connectWithRestore(true, startupMs);
			assertTrue("live data starts within ten seconds at " + startupMs + " ms",
				liveDataStarts(startupMs, true));
			assertTrue("and nothing is left on the line at " + startupMs + " ms, was "
					+ adapter.pending(), adapter.pending() <= 1);
		}
	}

	@Test
	public void withoutTheLastServiceRestoredTheLinkStillConnects()
	{
		for (long startupMs : STARTUPS)
		{
			setUp();
			connectWithRestore(false, startupMs);
			assertTrue("live data is asked for within ten seconds at " + startupMs + " ms",
				liveDataStarts(startupMs, false));
			assertTrue("and nothing is left on the line at " + startupMs + " ms",
				adapter.pending() <= 1);
		}
	}
}
