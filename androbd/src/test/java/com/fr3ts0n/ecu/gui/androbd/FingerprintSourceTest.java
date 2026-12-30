package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.SupportedPids;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/**
 * The fingerprint is built from the engine computer's own answer, whatever order
 * the computers answer in, and an answer whose sender is not known is not given
 * to a computer at all.
 */
public class FingerprintSourceTest
{
	private static final String ENGINE = "7E8";
	private static final String ENGINE_29 = "18DAF110";
	private static final String TRANSMISSION = "7E9";

	@Before
	public void fresh()
	{
		SupportedPids.reset();
	}

	@After
	public void clean()
	{
		SupportedPids.reset();
	}

	@Test
	public void theEngineComputerIsChosenWhateverTheOrder()
	{
		// the engine answers first
		SupportedPids.note(0x00, ENGINE, 0xBE3EA813L);
		SupportedPids.note(0x00, TRANSMISSION, 0x88180011L);
		assertEquals(ENGINE, TripService.engineAddress(SupportedPids.addresses()));
		assertEquals("BE3EA813", SupportedPids.answer(0x00, ENGINE));
	}

	@Test
	public void theEngineIsStillChosenWhenTheTransmissionAnswersFirst()
	{
		SupportedPids.note(0x00, TRANSMISSION, 0x88180011L);
		SupportedPids.note(0x00, ENGINE, 0xBE3EA813L);
		assertEquals(ENGINE, TripService.engineAddress(SupportedPids.addresses()));
		// and the engine's own answer is the one the fingerprint uses
		assertEquals("BE3EA813", SupportedPids.answer(0x00, ENGINE));
	}

	@Test
	public void aTwentyNineBitEngineIsChosenToo()
	{
		SupportedPids.note(0x00, "18DAF118", 0x88180011L);
		SupportedPids.note(0x00, ENGINE_29, 0xBE3EA813L);
		assertEquals(ENGINE_29, TripService.engineAddress(SupportedPids.addresses()));
	}

	@Test
	public void aSingleComputerIsUsedEvenWithoutItsName()
	{
		// K-line: the only address which answered is the engine
		SupportedPids.note(0x00, "48", 0xBE3EA813L);
		assertEquals("48", TripService.engineAddress(SupportedPids.addresses()));
	}

	@Test
	public void anAnswerWithoutASenderIsNotGivenToAComputer()
	{
		// headers off: the answer arrived with no sender, so it is not kept
		SupportedPids.note(0x00, "", 0xBE3EA813L);
		SupportedPids.note(0x00, null, 0xBE3EA813L);
		assertTrue(SupportedPids.addresses().isEmpty());
		assertNull(SupportedPids.answer(0x00, ""));
		assertEquals("", TripService.engineAddress(SupportedPids.addresses()));
	}

	@Test
	public void twoAnswersWhichAreNotTheEngineTakeTheLowest()
	{
		/* his A after b14, verbatim: "Use one shared rule for the engine address
		   everywhere, the same as in EcuChoice: 7E8, else 18DAF110, else the lowest
		   address." This test used to expect no address at all, which is what left his
		   Honda without a fingerprint; the rule he gave is the lowest. */
		SupportedPids.note(0x00, "7E9", 0x88180011L);
		SupportedPids.note(0x00, "7EA", 0x88180011L);
		assertEquals("7E9", TripService.engineAddress(SupportedPids.addresses()));
	}

	@Test
	public void theAddressHasNoLengthByte()
	{
		// 7E806 is what the parser produced before the fix; the address is 7E8
		assertEquals(ENGINE, TripService.engineAddress(Collections.singletonList("7E8")));
		assertEquals("", TripService.engineAddress(Arrays.asList("7E906", "7E806")));
	}
}
