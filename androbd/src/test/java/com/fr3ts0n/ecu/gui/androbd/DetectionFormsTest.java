package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.SupportedPids;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * His K5: the detection answers arrive in more than one form - with and without the
 * spaces an adapter may ignore being told to drop - and on the K-line as before. The
 * address found must be the real computer in every form, nothing invented, and the
 * K-line must send exactly what b12 sent.
 */
public class DetectionFormsTest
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

	/**
	 * the setup runs to the detection, the adapter itself answers nothing, and the
	 * answer lines are handed in exactly as he wrote them
	 */
	private void detecting(String... lines)
	{
		link.noDataFor("0100", "0120");
		link.advance(20000L);
		for (String one : lines)
		{
			prot.handleTelegram(one.toCharArray());
		}
	}

	@Test
	public void elevenBitWithoutSpaces()
	{
		detecting("7E8064100BE3EA813");
		assertTrue("the engine computer: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("7E8"));
	}

	@Test
	public void twentyNineBitWithoutSpaces()
	{
		detecting("18DAF110064100BE3EA813");
		assertTrue("the engine computer: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("18DAF110"));
	}

	@Test
	public void elevenBitWithSpaces()
	{
		detecting("7E8 06 41 00 BE 3E A8 13");
		assertTrue("the engine computer: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("7E8"));
	}

	@Test
	public void twentyNineBitWithSpaces()
	{
		detecting("18DAF110 06 41 00 BE 3E A8 13");
		assertTrue("the engine computer: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("18DAF110"));
	}

	@Test
	public void twoComputersInBothOrders()
	{
		detecting("7E8064100BE3EA813", "7E906410080000000");
		assertEquals("exactly two computers: " + SupportedPids.addresses(), 2,
			SupportedPids.addresses().size());
		assertTrue("the engine: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("7E8"));
		assertTrue("the other one: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("7E9"));
	}

	@Test
	public void twoComputersTheOtherOneFirst()
	{
		detecting("7E906410080000000", "7E8064100BE3EA813");
		assertEquals("exactly two computers: " + SupportedPids.addresses(), 2,
			SupportedPids.addresses().size());
		assertFalse("nothing invented: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("41"));
	}

	@Test
	public void anAnswerWithFortyOneInItsData()
	{
		// the payload carries 41 twice: the address is still the engine's and the
		// answer still starts at its service
		detecting("7E80641004141A813");
		assertTrue("the engine computer: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("7E8"));
		assertFalse("no invented address: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains("41"));
	}

	@Test
	public void theKlineFormOfHisYaris()
	{
		detecting("486B104100BE3EB811");
		// the K-line keeps the ISO address handling it always had, and no filter or
		// header command is added for it
		assertFalse("no CAN filter command on the K-line: " + link.sent(),
			link.sent().toString().contains("ATCRA"));
	}

	@Test
	public void theKlineFormWithSpacesIsReadLikeTheOneWithout()
	{
		/* His K5 follow-up: an adapter which ignores ATS0 writes spaces between the
		   bytes. That form threw NumberFormatException in the ISO handling; it must
		   go through the same path and send the same commands as the form without. */
		detecting("48 6B 10 41 00 BE 3E B8 11");
		List<String> spaced = new java.util.ArrayList<String>(link.sent());

		setUp();
		detecting("486B104100BE3EB811");
		List<String> plain = link.sent();

		assertEquals("the same commands go out: " + spaced + " against " + plain,
			plain, spaced);
		assertFalse("and no CAN filter command on the K-line: " + spaced,
			spaced.toString().contains("ATCRA"));
	}
}
