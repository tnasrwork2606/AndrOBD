/*
 * Yaris Monitor - the lamp sentence on the Vehicle Info page, his point 8
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.Test;

/**
 * His point 8: the lamp text says who reports the lamp, because the engine computer
 * can report the lamp on while the dashboard lamp is off.
 */
public class LampTextTest
{
	@Test
	public void theSentenceSaysWhichComputerReportsTheLamp()
	{
		ObdProt.LampReport on = new ObdProt.LampReport("7E8", true, 2);
		String text = VidComputers.lampText(on);
		assertTrue("it says the computer reports it: " + text,
			text.startsWith("The computer reports the lamp on"));
		assertTrue("and how many codes: " + text, text.contains("2 code(s)"));
	}

	@Test
	public void aLampOffSaysSo()
	{
		String text = VidComputers.lampText(new ObdProt.LampReport("7E8", false, 0));
		assertEquals("The computer reports the lamp off, 0 code(s)", text);
	}

	@Test
	public void noLampReportIsAnEmptySentence()
	{
		assertEquals("", VidComputers.lampText(null));
	}
}
