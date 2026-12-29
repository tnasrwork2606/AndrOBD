/*
 * Yaris Monitor - the words of the Fault Codes page, his K9 rules
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.EcuCodeItem;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.Test;

import java.util.List;

/**
 * His K9: the page is never blank, "No trouble codes set" only when all three
 * services answered and none has a code, a car without 0A says so, and every code
 * says which computer sent it and what kind it is.
 */
public class CodePageTest
{
	@Test
	public void thePageSaysReadingWhileTheCarIsAsked()
	{
		List<String> lines = CodePage.header(new CodePage.Read().reading());
		assertEquals(1, lines.size());
		assertEquals(CodePage.READING, lines.get(0));
	}

	@Test
	public void theCodesComeWithoutAnythingAboveThem()
	{
		CodePage.Read read = new CodePage.Read().codes(2);
		assertTrue("no heading over real codes: " + CodePage.header(read),
			CodePage.header(read).isEmpty());
		assertEquals("and the note about what is not read", CodePage.ABS_NOTE,
			CodePage.note(read));
	}

	@Test
	public void noTroubleCodesSetOnlyWhenEveryServiceAnswered()
	{
		CodePage.Read read = new CodePage.Read().answered(true, true, true);
		List<String> lines = CodePage.header(read);
		assertTrue("all three answered and none has a code: " + lines,
			lines.contains(CodePage.NO_CODES));
		assertTrue("and the heading he asked for: " + lines,
			lines.contains(CodePage.NO_ENGINE_CODES));
		assertTrue("and the note about the ABS: " + lines, lines.contains(CodePage.ABS_NOTE));
	}

	@Test
	public void oneServiceSilentIsNotNoCodes()
	{
		// 03 answered with nothing, 07 answered with nothing, 0A stayed silent
		CodePage.Read read = new CodePage.Read().answered(true, true, false);
		List<String> lines = CodePage.header(read);
		assertFalse("not every service answered: " + lines, lines.contains(CodePage.NO_CODES));
		assertEquals("the car did not answer: " + lines, CodePage.NO_ANSWER, lines.get(0));
	}

	@Test
	public void aCarWithoutPermanentCodesSaysSoAndIsDecidedFromTheOtherTwo()
	{
		CodePage.Read read = new CodePage.Read().answered(true, true, false)
			.permanentUnsupported();
		assertEquals(CodePage.NO_PERMANENT, CodePage.permanentNote(read));
		List<String> lines = CodePage.header(read);
		assertTrue("03 and 07 answered, so the page says there are no codes: " + lines,
			lines.contains(CodePage.NO_CODES));
	}

	@Test
	public void everyCodeSaysWhatKindItIsAndWhichComputerSentIt()
	{
		EcuCodeItem stored = new EcuCodeItem("P0133", "O2 sensor slow");
		stored.put(EcuCodeItem.FID_STATUS, Integer.valueOf(ObdProt.OBD_SVC_READ_CODES));
		assertEquals("P0133 (stored): O2 sensor slow", CodePage.codeLine(stored));

		EcuCodeItem pending = new EcuCodeItem("P0300", "Misfire");
		pending.put(EcuCodeItem.FID_STATUS, Integer.valueOf(ObdProt.OBD_SVC_PENDINGCODES));
		assertTrue("a pending code says pending: " + CodePage.codeLine(pending),
			CodePage.codeLine(pending).contains("(pending)"));

		EcuCodeItem permanent = new EcuCodeItem("P0420", "Catalyst");
		permanent.put(EcuCodeItem.FID_STATUS, Integer.valueOf(ObdProt.OBD_SVC_PERMACODES));
		assertTrue("a permanent code says permanent: " + CodePage.codeLine(permanent),
			CodePage.codeLine(permanent).contains("(permanent)"));
	}
}
