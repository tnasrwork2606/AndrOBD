package com.fr3ts0n.ecu.prot.obd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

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
		assertEquals("one item", 1, frame.itemCount);
		assertEquals("the payload without the length byte", 6, frame.payload.length);
		assertEquals(0x49, frame.payload[0] & 0xFF);
	}

	@Test
	public void theCountIsTwentyOnTheBmwAnswer()
	{
		// his example: 0x140E, and 0x14 is the item count, twenty
		CanFrames frame = CanFrames.parse("7E8 06 49 02 14 00 00 00", ObdProt.OBD_SVC_VEH_INFO);
		assertEquals("twenty items", 20, frame.itemCount);
	}

	@Test
	public void twoComputersKeepTheirOwnAddress()
	{
		CanFrames engine = CanFrames.parse("7E8 06 49 02 01 31 47 31", ObdProt.OBD_SVC_VEH_INFO);
		CanFrames other = CanFrames.parse("7E9 06 49 02 01 54 43 4D", ObdProt.OBD_SVC_VEH_INFO);
		assertEquals("7E8", engine.address);
		assertEquals("7E9", other.address);
		assertFalse("they are not the same computer", engine.address.equals(other.address));
	}

	@Test
	public void aTwentyNineBitAnswerCarriesItsAddress()
	{
		CanFrames frame = CanFrames.parse("18DAF110 06 49 02 01 31 47 31",
			ObdProt.OBD_SVC_VEH_INFO);
		assertEquals("18DAF110", frame.address);
		assertEquals("one item", 1, frame.itemCount);
	}

	@Test
	public void aKlineAnswerHasNoAddress()
	{
		CanFrames frame = CanFrames.parse("49 02 01 31 47 31", ObdProt.OBD_SVC_VEH_INFO);
		assertNull("no address on the K-line", frame.address);
		assertEquals("one item", 1, frame.itemCount);
		assertTrue("and the payload is passed through", frame.payload.length >= 6);
	}

	@Test
	public void onlyVehicleInfoAndMonitorResultsAnnounceACount()
	{
		byte[] live = new byte[]{0x41, 0x0C, 0x1A, (byte) 0xF8};
		assertEquals("a live answer announces nothing", -1,
			CanFrames.countOf(live, ObdProt.OBD_SVC_DATA));
		byte[] info = new byte[]{0x49, 0x02, 0x01, 0x31};
		assertEquals("the info answer announces one", 1,
			CanFrames.countOf(info, ObdProt.OBD_SVC_VEH_INFO));
	}

	@Test
	public void theCountIsTakenOutBeforeParsing()
	{
		byte[] info = new byte[]{0x49, 0x02, 0x01, 0x31, 0x47, 0x31};
		byte[] rest = CanFrames.withoutCount(info, ObdProt.OBD_SVC_VEH_INFO);
		assertEquals("only the count byte is gone", 5, rest.length);
		assertEquals("the service stays", 0x49, rest[0] & 0xFF);
		assertEquals("the PID stays", 0x02, rest[1] & 0xFF);
		assertEquals("and the data starts here", 0x31, rest[2] & 0xFF);
		byte[] live = new byte[]{0x41, 0x0C, 0x1A, (byte) 0xF8};
		assertEquals("a live answer is untouched", 4,
			CanFrames.withoutCount(live, ObdProt.OBD_SVC_DATA).length);
	}

	@Test
	public void theCountIsFoundInTheHexPayloadAndTakenOut()
	{
		assertEquals("twenty items", 20, CanFrames.countInHex("4902140102030405",
			ObdProt.OBD_SVC_VEH_INFO));
		assertEquals("the count byte is gone", "49020102030405",
			CanFrames.withoutCountHex("4902140102030405", ObdProt.OBD_SVC_VEH_INFO));
	}

	@Test
	public void aLivePayloadIsLeftAsItIs()
	{
		assertEquals("no count on a live answer", -1,
			CanFrames.countInHex("410C1AF8", ObdProt.OBD_SVC_DATA));
		assertEquals("and nothing is taken out", "410C1AF8",
			CanFrames.withoutCountHex("410C1AF8", ObdProt.OBD_SVC_DATA));
	}
}
