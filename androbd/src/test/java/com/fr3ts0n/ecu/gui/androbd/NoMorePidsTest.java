package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * R8: NO DATA to 0120 or 0140 is the end of the PID list, not a dead car.
 * <p>
 * Only 0100 is the search. A car which answers NO DATA to 0120 has no PIDs above
 * 0x20, which is the normal end of that part of the setup, but the answer was
 * taken for a car which is not there: the request was asked again for ever and the
 * setup never finished.
 */
public class NoMorePidsTest
{
	private static final long START = 1_700_000_000_000L;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
	}

	@After
	public void tearDown()
	{
		ObdProt.setPidDataListener(null);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
	}

	private ElmProt setup(ServiceSupervisor supervisor, BenchLink[] out)
	{
		ElmProt prot = new ElmProt();
		BenchLink link = new BenchLink(prot, clock);
		link.driveWith(supervisor);
		out[0] = link;
		// the car answers NO DATA to 0120 from the first connection, as he asked
		link.noDataFor("0120", "0140");
		prot.reset();
		link.advance(20000L);
		return prot;
	}

	@Test(timeout = 60000)
	public void noDataTo0120DoesNotRepeatTheRequestForEver()
	{
		ServiceSupervisor supervisor = new ServiceSupervisor();
		BenchLink[] link = new BenchLink[1];
		ElmProt prot = setup(supervisor, link);
		link[0].advance(20000L);
		assertTrue("the setup finished although the car has no PIDs above 0x20, status "
			+ prot.getStatus(), prot.getStatus() == ElmProt.STAT.ECU_DETECTED
			|| prot.getStatus() == ElmProt.STAT.CONNECTED);
		int asked = 0;
		for (String command : link[0].sent())
		{
			if ("0120".equals(command))
			{
				asked++;
			}
		}
		assertTrue("0120 is asked once, not again every four seconds: " + asked,
			asked <= 2);
	}

	// the case with the car off first is the one CarOffTest covers, and it passes
}
