package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.SupportedPids;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * His K5: the addresses come from the detection of that car. A CAN answer carries
 * its address as a word of its own, three hex digits on 11 bit and eight on 29 bit,
 * and it must be read that way and not as an ISO address.
 */
public class DetectionAddressTest
{
	private static final long START = 1_700_000_000_000L;

	private ElmProt prot;
	private BenchLink link;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		SupportedPids.reset();
		BenchLink.MutableClock clock = new BenchLink.MutableClock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		link = new BenchLink(prot, clock);
		prot.reset();
	}

	@After
	public void tearDown()
	{
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		SupportedPids.reset();
	}

	@Test
	public void bothComputersAreKnownByTheirOwnAddress()
	{
		link.answerDetectionFromTwoComputers();
		// during the detection the app asks for the headers, so the adapter answers
		// with the address of the computer in front of each line
		link.answerWithHeaders(true);
		link.advance(20000L);
		assertTrue("the engine computer: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("7E8"));
		assertTrue("the second computer: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("7E9"));
	}
}
