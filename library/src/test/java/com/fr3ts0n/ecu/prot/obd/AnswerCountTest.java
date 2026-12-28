package com.fr3ts0n.ecu.prot.obd;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The expected number of answers on a CAN live request.
 * <p>
 * His K3: on the BMW the rpm changed only every 2.4 to 2.8 seconds and the Honda
 * graph was cut into dashes, because the adapter waits for more answers after each
 * one. The count is tried once per connection, only on CAN, and only where it is
 * safe.
 */
class AnswerCountTest
{
	private static final int CAN_11_500 = 0x06;

	private AnswerCount count;

	@BeforeEach
	void setUp()
	{
		count = new AnswerCount();
		count.onProtocol("AUTO, ISO 15765-4 (CAN 11/500)");
	}

	@AfterEach
	void tearDown()
	{
		count.reset();
	}

	@Test
	void theFourCanProtocolsAreRecognised()
	{
		assertTrue(AnswerCount.isCanProtocol("6"), "ATDPN 6");
		assertTrue(AnswerCount.isCanProtocol("7"), "ATDPN 7");
		assertTrue(AnswerCount.isCanProtocol("8"), "ATDPN 8");
		assertTrue(AnswerCount.isCanProtocol("9"), "ATDPN 9");
		assertTrue(AnswerCount.isCanProtocol("AUTO, ISO 15765-4 (CAN 11/500)"),
			"the ATDP description");
		assertFalse(AnswerCount.isCanProtocol("3"), "K-line is not counted");
		assertFalse(AnswerCount.isCanProtocol("AUTO"), "no protocol yet");
		assertFalse(AnswerCount.isCanProtocol("SAE J1939 CAN (29 bit ID, 250* kbaud)"),
			"J1939 is not one of the four");
		assertFalse(AnswerCount.isCanProtocol(null));
		assertFalse(AnswerCount.isCanProtocol(""));
	}

	@Test
	void aLiveRequestOnCanAsksForOneAnswer()
	{
		assertEquals(count.apply("010C\r", ObdProt.OBD_SVC_DATA, 0x0C), "010C1\r");
		assertEquals(count.apply("010D\r", ObdProt.OBD_SVC_DATA, 0x0D), "010D1\r");
		assertTrue(count.isWorking() || !count.isDropped(), "and the count is in use");
	}

	@Test
	void theBitFieldAndTheLampAreNeverCounted()
	{
		assertEquals(count.apply("0100\r", ObdProt.OBD_SVC_DATA, 0x00), "0100\r");
		assertEquals(count.apply("0120\r", ObdProt.OBD_SVC_DATA, 0x20), "0120\r");
		assertEquals(count.apply("0140\r", ObdProt.OBD_SVC_DATA, 0x40), "0140\r");
		assertEquals(count.apply("0101\r", ObdProt.OBD_SVC_DATA, 0x01), "0101\r");
		assertFalse(AnswerCount.mayCount(ObdProt.OBD_SVC_DATA, 0x00));
		assertFalse(AnswerCount.mayCount(ObdProt.OBD_SVC_DATA, 0x01));
		assertTrue(AnswerCount.mayCount(ObdProt.OBD_SVC_DATA, 0x0C));
	}

	@Test
	void theOtherServicesAreNeverCounted()
	{
		assertEquals(count.apply("03\r", ObdProt.OBD_SVC_READ_CODES, 0), "03\r");
		assertEquals(count.apply("0200\r", ObdProt.OBD_SVC_FREEZEFRAME, 0x00), "0200\r");
		assertEquals(count.apply("0902\r", ObdProt.OBD_SVC_VEH_INFO, 0x02), "0902\r");
	}

	@Test
	void theKLineRequestIsNotChangedAtAll()
	{
		AnswerCount kline = new AnswerCount();
		kline.onProtocol("AUTO, ISO 14230-4 (KWP FAST)");
		assertFalse(kline.isCan(), "K-line is not a CAN protocol");
		assertEquals(kline.apply("010C\r", ObdProt.OBD_SVC_DATA, 0x0C), "010C\r");
	}

	@Test
	void aRefusedCountIsDroppedForTheWholeConnection()
	{
		count.apply("010C\r", ObdProt.OBD_SVC_DATA, 0x0C);
		count.onAnswer(false);
		assertTrue(count.isDropped(), "the count is dropped");
		assertFalse(count.isWorking(), "and no longer in use");
		assertEquals("010C\r", count.apply("010C\r", ObdProt.OBD_SVC_DATA, 0x0C), "the normal request from now on");
		assertEquals("010D\r", count.apply("010D\r", ObdProt.OBD_SVC_DATA, 0x0D), "also for another PID");
		// a new connection may try again
		count.reset();
		count.onProtocol("6");
		assertEquals("010C1\r", count.apply("010C\r", ObdProt.OBD_SVC_DATA, 0x0C), "a new connection tries again");
	}

	@Test
	void aGoodAnswerKeepsTheCount()
	{
		count.apply("010C\r", ObdProt.OBD_SVC_DATA, 0x0C);
		count.onAnswer(true);
		assertTrue(count.isWorking(), "the count stays");
		assertFalse(count.isDropped(), "and is not dropped");
		assertEquals("010D1\r", count.apply("010D\r", ObdProt.OBD_SVC_DATA, 0x0D), "so the next request carries it too");
	}

	@Test
	void anotherProtocolStartsFromNothing()
	{
		count.apply("010C\r", ObdProt.OBD_SVC_DATA, 0x0C);
		count.onAnswer(false);
		assertTrue(count.isDropped());
		count.onProtocol("AUTO, ISO 15765-4 (CAN 29/500)");
		assertFalse(count.isDropped(), "a different protocol is a new attempt");
	}
}
