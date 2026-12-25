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
 * R5: the halt rule belongs to the live data.
 * <p>
 * "Text without a live answer for five seconds" was also measured while service 2
 * or 9 was read. Those reads have no live answers by their nature, so the line was
 * halted again and again and the request rate fell to about half. Only service 1
 * is measured this way now.
 */
public class FreezeFrameHaltTest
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

	/** live data flows first, so there is a live answer to be measured from */
	private BenchLink startLiveData(ElmProt prot)
	{
		BenchLink link = new BenchLink(prot, clock);
		prot.reset();
		link.advance(20000L);
		assertTrue("the setup finished", prot.getStatus() == ElmProt.STAT.ECU_DETECTED
			|| prot.getStatus() == ElmProt.STAT.CONNECTED);
		prot.setService(ObdProt.OBD_SVC_DATA, false);
		link.advance(3000L);
		assertTrue("live data flows", link.liveAnswers() > 0);
		return link;
	}

	/** how often the line is halted while that service is read with text arriving */
	private int haltsWhileReading(int service, long ms)
	{
		ElmProt prot = new ElmProt();
		BenchLink link = startLiveData(prot);
		prot.setService(service, false);
		link.chatter();
		int halts = 0;
		boolean was = prot.isHalted();
		for (long t = 0L; t < ms; t += 250L)
		{
			link.advance(250L);
			boolean now = prot.isHalted();
			if (now && !was)
			{
				halts++;
			}
			was = now;
		}
		return halts;
	}

	@Test(timeout = 120000)
	public void readingFreezeFrameNeverHaltsTheLine()
	{
		int halts = haltsWhileReading(ObdProt.OBD_SVC_FREEZEFRAME, 25000L);
		assertEquals("a freeze frame read has no live answers by its nature: the line "
			+ "must not be halted for it", 0, halts);
	}

	@Test(timeout = 120000)
	public void readingVehicleInformationNeverHaltsTheLine()
	{
		int halts = haltsWhileReading(ObdProt.OBD_SVC_VEH_INFO, 25000L);
		assertEquals("a vehicle information read has no live answers either", 0, halts);
	}

	// the halt rule itself is unchanged for live data, and StallClockTest measures it
}
