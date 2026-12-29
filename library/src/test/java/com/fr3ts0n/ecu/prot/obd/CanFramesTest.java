package com.fr3ts0n.ecu.prot.obd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * His K5: on CAN the first byte of a service 09 answer is the number of items, and
 * two computers answer with their own address in front of every line.
 */
public class CanFramesTest
{
	@Test
	public void anElevenBitAnswerCarriesItsAddress()
	{
		CanFrames frame = CanFrames.parse("7E8 06 49 02 01 31 47 31", ObdProt.OBD_SVC_VEH_INFO);
		assertEquals("7E8", frame.address);
		assertEquals(1, frame.itemCount, "one item");
		assertEquals(6, frame.payload.length, "the payload without the length byte");
		assertEquals(0x49, frame.payload[0] & 0xFF);
	}

	@Test
	public void theCountIsTwentyOnTheBmwAnswer()
	{
		// his example: 0x140E, and 0x14 is the item count, twenty
		CanFrames frame = CanFrames.parse("7E8 06 49 02 14 00 00 00", ObdProt.OBD_SVC_VEH_INFO);
		assertEquals(20, frame.itemCount, "twenty items");
	}

	@Test
	public void twoComputersKeepTheirOwnAddress()
	{
		CanFrames engine = CanFrames.parse("7E8 06 49 02 01 31 47 31", ObdProt.OBD_SVC_VEH_INFO);
		CanFrames other = CanFrames.parse("7E9 06 49 02 01 54 43 4D", ObdProt.OBD_SVC_VEH_INFO);
		assertEquals("7E8", engine.address);
		assertEquals("7E9", other.address);
		assertFalse(engine.address.equals(other.address), "they are not the same computer");
	}

	@Test
	public void aTwentyNineBitAnswerCarriesItsAddress()
	{
		CanFrames frame = CanFrames.parse("18DAF110 06 49 02 01 31 47 31",
			ObdProt.OBD_SVC_VEH_INFO);
		assertEquals("18DAF110", frame.address);
		assertEquals(1, frame.itemCount, "one item");
	}

	@Test
	public void aKlineAnswerHasNoAddress()
	{
		CanFrames frame = CanFrames.parse("49 02 01 31 47 31", ObdProt.OBD_SVC_VEH_INFO);
		assertNull(frame.address, "no address on the K-line");
		assertEquals(1, frame.itemCount, "one item");
		assertTrue(frame.payload.length >= 6, "and the payload is passed through");
	}

	@Test
	public void onlyVehicleInfoAndMonitorResultsAnnounceACount()
	{
		byte[] live = new byte[]{0x41, 0x0C, 0x1A, (byte) 0xF8};
		assertEquals(-1, CanFrames.countOf(live, ObdProt.OBD_SVC_DATA), "a live answer announces nothing");
		byte[] info = new byte[]{0x49, 0x02, 0x01, 0x31};
		assertEquals(1, CanFrames.countOf(info, ObdProt.OBD_SVC_VEH_INFO), "the info answer announces one");
	}

	@Test
	public void theCountIsTakenOutBeforeParsing()
	{
		byte[] info = new byte[]{0x49, 0x02, 0x01, 0x31, 0x47, 0x31};
		byte[] rest = CanFrames.withoutCount(info, ObdProt.OBD_SVC_VEH_INFO);
		assertEquals(5, rest.length, "only the count byte is gone");
		assertEquals(0x49, rest[0] & 0xFF, "the service stays");
		assertEquals(0x02, rest[1] & 0xFF, "the PID stays");
		assertEquals(0x31, rest[2] & 0xFF, "and the data starts here");
		byte[] live = new byte[]{0x41, 0x0C, 0x1A, (byte) 0xF8};
		assertEquals(4, CanFrames.withoutCount(live, ObdProt.OBD_SVC_DATA).length, "a live answer is untouched");
	}

	@Test
	public void theCountIsFoundInTheHexPayloadAndTakenOut()
	{
		assertEquals(20, CanFrames.countInHex("4902140102030405",
			ObdProt.OBD_SVC_VEH_INFO), "twenty items");
		assertEquals("49020102030405", CanFrames.withoutCountHex("4902140102030405", ObdProt.OBD_SVC_VEH_INFO), "the count byte is gone");
	}

	@Test
	public void aLivePayloadIsLeftAsItIs()
	{
		assertEquals(-1, CanFrames.countInHex("410C1AF8", ObdProt.OBD_SVC_DATA), "no count on a live answer");
		assertEquals("410C1AF8", CanFrames.withoutCountHex("410C1AF8", ObdProt.OBD_SVC_DATA), "and nothing is taken out");
	}
}
