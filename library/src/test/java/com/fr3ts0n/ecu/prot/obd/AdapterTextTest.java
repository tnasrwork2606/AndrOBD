/*
 * Yaris Monitor - the adapter's own text, with and without spaces
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * His K5 follow-up: the spaces change must not touch the adapter's own text.
 * <p>
 * An adapter which ignores the command to drop the spaces writes "NO DATA" where
 * another writes "NODATA", "UNABLE TO CONNECT" where another writes
 * "UNABLETOCONNECT", and the K-line init failure as "BUS INIT: ...ERROR" or
 * "BUSINIT:...ERROR". All of them were recognised in b12 because the comparison
 * is made without the spaces, and that stays true: one test per text, the form
 * with spaces and the form without, both giving the same answer.
 */
class AdapterTextTest
{
	@Test
	void noDataWithSpacesAndWithout()
	{
		assertEquals(ElmProt.RSP_ID.NODATA, ElmProt.getResponseId("NO DATA"));
		assertEquals(ElmProt.RSP_ID.NODATA, ElmProt.getResponseId("NODATA"));
	}

	@Test
	void unableToConnectWithSpacesAndWithout()
	{
		assertEquals(ElmProt.RSP_ID.NOCONN, ElmProt.getResponseId("UNABLE TO CONNECT"));
		assertEquals(ElmProt.RSP_ID.NOCONN, ElmProt.getResponseId("UNABLETOCONNECT"));
	}

	@Test
	void busInitErrorWithSpacesAndWithout()
	{
		assertEquals(ElmProt.RSP_ID.BUSINIERR3, ElmProt.getResponseId("BUS INIT: ...ERROR"));
		assertEquals(ElmProt.RSP_ID.BUSINIERR3, ElmProt.getResponseId("BUSINIT:...ERROR"));
	}

	@Test
	void versionTextWithSpacesAndWithout()
	{
		assertEquals(ElmProt.RSP_ID.MODEL, ElmProt.getResponseId("ELM327 v1.5"));
		assertEquals(ElmProt.RSP_ID.MODEL, ElmProt.getResponseId("ELM327v1.5"));
	}

	@Test
	void searchingWithSpacesAndWithout()
	{
		assertEquals(ElmProt.RSP_ID.SEARCH, ElmProt.getResponseId("SEARCHING..."));
		assertEquals(ElmProt.RSP_ID.SEARCH, ElmProt.getResponseId("SEARCHING..."));
	}

	@Test
	void aProtocolNameIsNoDataAnswerInEitherForm()
	{
		// the protocol name the adapter reports is not a reading: it must not be
		// taken for an answer, in either form
		assertEquals(ElmProt.RSP_ID.UNKNOWN,
			ElmProt.getResponseId("AUTO, ISO 15765-4 (CAN 11/500)"));
		assertEquals(ElmProt.RSP_ID.UNKNOWN,
			ElmProt.getResponseId("AUTO,ISO15765-4(CAN11/500)"));
	}

	/**
	 * His K5 review, item 6: the answer is stored under the computer the filter lets
	 * through, and that computer is written the way the detection writes it: three
	 * hex digits on an 11 bit bus, eight on a 29 bit one, and nothing at all when no
	 * filter is set.
	 */
	@Test
	void theAddressOfTheComputerIsWrittenAsTheDetectionWritesIt()
	{
		org.junit.jupiter.api.Assertions.assertEquals("7E8", ElmProt.addressText(0x7E8));
		org.junit.jupiter.api.Assertions.assertEquals("18DAF110",
			ElmProt.addressText(0x18DAF110));
		org.junit.jupiter.api.Assertions.assertNull(ElmProt.addressText(0));
	}
}
