/*
 * Yaris Monitor - the ten minutes do not start again after a reset
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.CarReadiness;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * His point 6 after b14: "The ten minutes start again after every reset()." In his simulation
 * with a sleeping car and one elm.reset() every three minutes the app never stopped in thirty
 * minutes. A reset is not a new car: the waiting time stays, and only a good answer or him
 * pressing connect sets it back.
 */
public class TenMinutesSurviveTest
{
	private static final long START = 1_700_000_000_000L;

	@Test
	public void aSecondWaitingKeepsTheFirstMoment()
	{
		CarReadiness readiness = new CarReadiness();
		assertTrue("the waiting begins", readiness.onNoAnswer(START));
		assertFalse("and a second one does not begin again",
			readiness.onNoAnswer(START + 180_000L));
		assertEquals("so the moment of the first one is kept", START,
			readiness.waitingSinceMs());
		assertTrue("and the ten minutes are counted from it",
			readiness.hasGivenUp(START + CarReadiness.GIVE_UP_MS));
	}

	@Test
	public void aGoodAnswerSetsItBack()
	{
		CarReadiness readiness = new CarReadiness();
		readiness.onNoAnswer(START);
		assertTrue("the car answers well", readiness.onGoodAnswer(START + 60_000L));
		assertEquals("so nothing is waited for any more", 0L, readiness.waitingSinceMs());
	}

	/** the protocol's own reset does not touch it, and his connect does */
	@Test
	public void theProtocolResetIsNotANewCar() throws IOException
	{
		String obd = read("library/src/main/java/com/fr3ts0n/ecu/prot/obd/ObdProt.java");
		int at = obd.indexOf("public void reset()");
		assertTrue("the protocol reset is there", at >= 0);
		String method = obd.substring(at, obd.indexOf("synchronized", at + 10));
		assertFalse("it does not reset the readiness", method.contains("carReady.reset()"));

		String service = read("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/TripService.java");
		assertTrue("his own connect sets it back", service.contains("ObdProt.readiness().reset()"));
	}

	private static String read(String path) throws IOException
	{
		File file = new File(path);
		if (!file.exists())
		{
			file = new File("androbd/" + path);
		}
		if (!file.exists())
		{
			file = new File(path.replace("androbd/src", "src"));
		}
		if (!file.exists())
		{
			file = new File("../" + path);
		}
		if (!file.exists())
		{
			file = new File("../" + path.replace("androbd/src", "src"));
		}
		assertTrue("the file is there: " + file.getAbsolutePath(), file.exists());
		return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
	}
}
