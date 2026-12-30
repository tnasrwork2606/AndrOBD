/*
 * Yaris Monitor - the Fault Codes page is never blank
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.EcuCodeItem;
import com.fr3ts0n.ecu.ObdCodeItem;
import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * His point 6 after b14: the Fault Codes page must never be blank. While the car is being
 * asked it says Reading..., and the answer replaces that line with the codes, with "No
 * trouble codes set", or with "The car did not answer".
 */
public class FaultCodesPageTest
{
	private ElmProt prot;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		prot = new ElmProt();
		prot.reset();
	}

	@After
	public void tearDown()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
	}

	/** @return the lines the page shows, in the order of the list */
	private List<String> lines()
	{
		List<String> out = new ArrayList<String>();
		for (Object one : ObdProt.tCodes.values())
		{
			if (one instanceof EcuCodeItem)
			{
				// the description column, which is the text the page writes
				out.add(String.valueOf(((EcuCodeItem) one).get(EcuCodeItem.FID_DESCRIPT)));
			}
		}
		return out;
	}

	@Test
	public void thePageSaysReadingWhileTheCarIsAsked()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		assertFalse("the page is not blank", ObdProt.tCodes.isEmpty());
		assertEquals("it says Reading...", "Reading...", lines().get(0));
	}

	@Test
	public void aCodeReplacesTheReadingLine()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		ObdProt.setAnswerAddress("7E8");
		prot.handleTelegram("43020133".toCharArray());

		List<String> shown = lines();
		assertFalse("the page is not blank", shown.isEmpty());
		assertFalse("and it no longer says Reading...", shown.contains("Reading..."));
	}

	@Test
	public void aCarWithNoCodesSaysSo()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES);
		ObdProt.setAnswerAddress("7E8");
		prot.handleTelegram("4300".toCharArray());

		List<String> shown = lines();
		assertTrue("the page says there are no codes: " + shown,
			shown.contains("No trouble codes set"));
	}

	@Test
	public void thePageSaysTheCarIsNotReady()
	{
		ObdProt.readiness().reset();
		ObdProt.readiness().onMaskRefused(1_700_000_000_000L);
		prot.setService(ObdProt.OBD_SVC_READ_CODES);

		assertFalse("the page is not blank", ObdProt.tCodes.isEmpty());
		assertEquals("and it says why", "Car not ready. Start the engine",
			lines().get(0));
	}
}
