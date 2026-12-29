/*
 * Yaris Monitor - two computers, their answer lines kept apart (his K5)
 */

package com.fr3ts0n.ecu.prot.obd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CanAnswerAssemblerTest
{
	private static String hex(CanFrames answer)
	{
		StringBuilder out = new StringBuilder();
		for (byte one : answer.payload)
		{
			out.append(String.format("%02X", one & 0xFF));
		}
		return out.toString();
	}

	@Test
	public void oneAnswerOfOneComputer()
	{
		CanAnswerAssembler assembler = new CanAnswerAssembler();
		CanFrames answer = assembler.accept("7E8 04 41 0C 1A F8", ObdProt.OBD_SVC_DATA);
		assertNotNull("a single frame is a whole answer", answer);
		assertEquals("the engine computer", "7E8", answer.address);
		assertEquals("its payload without the length byte", "410C1AF8", hex(answer));
	}

	@Test
	public void aLongAnswerIsPutBackTogether()
	{
		CanAnswerAssembler assembler = new CanAnswerAssembler();
		// the VIN "LGCA0000RT4567890" in the 09 02 answer: first frame plus two
		// continuation lines, as the adapter sends them with the headers on
		assertNull("not before the first frame is full",
			assembler.accept("7E8 10 14 49 02 01 4C 47 43", ObdProt.OBD_SVC_VEH_INFO));
		assertNull("and not before the last line arrived",
			assembler.accept("7E8 21 41 30 30 30 30 52 54", ObdProt.OBD_SVC_VEH_INFO));
		CanFrames answer = assembler.accept("7E8 22 34 35 36 37 38 39 30", ObdProt.OBD_SVC_VEH_INFO);
		assertNotNull("the whole answer", answer);
		assertEquals("engine computer", "7E8", answer.address);
		assertEquals("the VIN and the one item it announces", "4902014C47434130303030525434353637383930", hex(answer));
		assertEquals("twenty bytes announced, twenty bytes kept", 40, hex(answer).length());
	}

	@Test
	public void twoComputersKeepTheirOwnLinesEvenWhenTheyArriveMixed()
	{
		CanAnswerAssembler assembler = new CanAnswerAssembler();
		// the engine and the transmission computer answer the same VIN request; the
		// lines come in mixed, and each answer must keep its own bytes
		assertNull("engine first frame", assembler.accept("7E8 10 14 49 02 01 4C 47 43", ObdProt.OBD_SVC_VEH_INFO));
		assertNull("transmission first frame", assembler.accept("7E9 10 14 49 02 01 41 41 42", ObdProt.OBD_SVC_VEH_INFO));
		assertNull("engine continues", assembler.accept("7E8 21 41 30 30 30 30 52 54", ObdProt.OBD_SVC_VEH_INFO));
		assertNull("transmission continues", assembler.accept("7E9 21 42 31 31 31 31 52 54", ObdProt.OBD_SVC_VEH_INFO));
		CanFrames engine = assembler.accept("7E8 22 34 35 36 37 38 39 30", ObdProt.OBD_SVC_VEH_INFO);
		CanFrames other = assembler.accept("7E9 22 39 39 39 39 58 59 5A", ObdProt.OBD_SVC_VEH_INFO);
		assertNotNull("the engine answer is complete", engine);
		assertNotNull("the other answer is complete", other);
		assertEquals("engine computer", "7E8", engine.address);
		assertEquals("transmission computer", "7E9", other.address);
		assertEquals("the engine's own bytes", "4902014C47434130303030525434353637383930", hex(engine));
		assertEquals("the other's own bytes", "490201414142423131313152543939393958595A", hex(other));
	}

	@Test
	public void aContinuationWithoutItsFirstFrameIsDropped()
	{
		CanAnswerAssembler assembler = new CanAnswerAssembler();
		assertNull("nothing to put it on", assembler.accept("7E9 21 43 41 30 30 30 30", ObdProt.OBD_SVC_VEH_INFO));
		assertNull("and it did not start an answer", assembler.accept("7E9 22 52 54 34 35 36 37", ObdProt.OBD_SVC_VEH_INFO));
	}

	@Test
	public void aKlineAnswerPassesThroughUnchanged()
	{
		CanAnswerAssembler assembler = new CanAnswerAssembler();
		CanFrames answer = assembler.accept("4902014C4743", ObdProt.OBD_SVC_VEH_INFO);
		assertNotNull("a line without a header is an answer of its own", answer);
		assertNull("no address", answer.address);
		assertEquals("unchanged", "4902014C4743", hex(answer));
	}

	@Test
	public void aFlowControlLineIsNoAnswer()
	{
		CanAnswerAssembler assembler = new CanAnswerAssembler();
		assertNull("flow control", assembler.accept("7E8 30 00 00", ObdProt.OBD_SVC_VEH_INFO));
	}

	@Test
	public void theItemCountOfAWholeAnswerIsRead()
	{
		CanAnswerAssembler assembler = new CanAnswerAssembler();
		CanFrames answer = assembler.accept("7E8 06 49 02 01 4C 47 43", ObdProt.OBD_SVC_VEH_INFO);
		assertNotNull(answer);
		assertEquals("one item announced", 1, answer.itemCount);
		assertTrue("and the count is taken out before parsing",
			"49024C4743".equals(CanFrames.withoutCountHex(hex(answer), ObdProt.OBD_SVC_VEH_INFO)));
	}
}
