package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Demo data plays whatever the app polls, so starting live data by itself must
 * leave the same PID list as choosing OBD Data in the menu. Without that, mass
 * air flow and the second throttle reading were missing from an automatic demo
 * start but present after a manual one.
 */
public class DemoPidListTest
{
	private ElmProt prot;
	private FakeAdapter adapter;

	@Before
	public void setUp()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setPidDataListener(null);
		ObdProt.resetFixedPid();
		prot = new ElmProt();
		prot.reset();
		adapter = new FakeAdapter(prot);
		// this car reports every PID as supported
		adapter.answer("0100", "4100FFFFFFFF");
		adapter.answer("0120", "4120FFFFFFFF");
		adapter.answer("0140", "4140FFFFFFFF");
		adapter.answer("0160", "4160FFFFFFFF");
		adapter.answer("0180", "4180FFFFFFFF");
		adapter.answer("01A0", "41A0FFFFFFFF");
		adapter.answer("01C0", "41C0FFFFFFFF");
		adapter.answer("01E0", "41E0FFFFFFFF");
		prot.sendCommand(ElmProt.CMD.RESET, 0);
		adapter.pump(60);
	}

	@After
	public void tearDown()
	{
		ObdProt.resetFixedPid();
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

	@Test
	public void theAutomaticDemoStartUsesTheTripList()
	{
		// what the recorder does when demo live data starts by itself
		assertTrue(DemoPidList.loadIfSupported(ObdProt.getSupportedPidCodes()));
		int[] fixed = ObdProt.getFixedPidCodes();
		assertTrue("mass air flow is polled", contains(fixed, 0x10));
		assertTrue("the second throttle is polled", contains(fixed, 0x47));
	}

	@Test
	public void theMenuWayUsesTheSameList()
	{
		// what MainActivity.setFixedPids does when OBD Data is chosen
		ObdProt.setFixedPid(TripPids.merge(ObdProt.getFixedPidCodes()));
		int[] manual = ObdProt.getFixedPidCodes();

		ObdProt.resetFixedPid();
		DemoPidList.loadIfSupported(ObdProt.getSupportedPidCodes());
		int[] automatic = ObdProt.getFixedPidCodes();

		assertArrayEquals("both ways poll the same PIDs", manual, automatic);
	}

	@Test
	public void aSelectionIsKeptInBothWays()
	{
		// a chart selection of one PID must survive the trip list being added
		ObdProt.setFixedPid(new int[]{0x0F});
		DemoPidList.loadIfSupported(ObdProt.getSupportedPidCodes());
		int[] automatic = ObdProt.getFixedPidCodes();

		ObdProt.resetFixedPid();
		ObdProt.setFixedPid(new int[]{0x0F});
		ObdProt.setFixedPid(TripPids.merge(ObdProt.getFixedPidCodes()));
		int[] manual = ObdProt.getFixedPidCodes();

		assertArrayEquals(manual, automatic);
		assertTrue(contains(automatic, 0x0F));
		assertTrue(contains(automatic, 0x10));
	}

	@Test
	public void nothingIsAppliedBeforeTheDemoReportsItsPids()
	{
		assertFalse(DemoPidList.loadIfSupported(new int[0]));
	}
}
