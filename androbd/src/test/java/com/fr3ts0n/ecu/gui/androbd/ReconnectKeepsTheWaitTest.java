/*
 * Yaris Monitor - only his own press on connect starts the ten minutes again
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.CarReadiness;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * His point 2 after the eight: the app's own Bluetooth retry called startConnection() too, so
 * every automatic reconnect started the ten minutes again and cleared the battery stop. Only his
 * press on connect may do that; the retry keeps the time.
 */
public class ReconnectKeepsTheWaitTest
{
	private static final long START = 1_700_000_000_000L;

	@Before
	public void setUp()
	{
		ObdProt.readiness().reset();
	}

	@After
	public void tearDown()
	{
		ObdProt.readiness().reset();
	}

	/**
	 * A sleeping car and an automatic reconnect every three minutes: the waiting keeps its
	 * first moment, so the app stops ten minutes after the last good answer and not later.
	 */
	@Test
	public void anAutomaticReconnectEveryThreeMinutesStillStopsAfterTen()
	{
		CarReadiness readiness = ObdProt.readiness();
		readiness.onGoodAnswer(START);
		readiness.onNoAnswer(START + 5000L);
		for (long at = START + 185_000L; at < START + 600_000L; at += 180_000L)
		{
			// the retry reconnects, which does not touch the waiting time
			assertEquals("the waiting keeps its first moment at " + at,
				START + 5000L, readiness.waitingSinceMs());
			assertFalse("and has not given up yet at " + at, readiness.hasGivenUp(at));
		}
		assertTrue("ten minutes after the last good answer it stops",
			readiness.hasGivenUp(START + 5000L + CarReadiness.GIVE_UP_MS));
	}

	/** his own press is the one thing which starts them again */
	@Test
	public void hisOwnPressStartsThemAgain()
	{
		CarReadiness readiness = ObdProt.readiness();
		readiness.onGoodAnswer(START);
		readiness.onNoAnswer(START + 5000L);
		readiness.reset();
		assertEquals("his press clears the waiting", 0L, readiness.waitingSinceMs());
	}

	/** the two paths in the service: his action resets, the retry does not */
	@Test
	public void onlyHisConnectResetsInTheService() throws IOException
	{
		String service = source();
		int action = service.indexOf("if (ACTION_CONNECT.equals(action))");
		assertTrue("his connect is there", action >= 0);
		String hisBlock = service.substring(action, service.indexOf("else if (ACTION_DEMO", action));
		assertTrue("his press starts the ten minutes again",
			hisBlock.contains("ObdProt.readiness().reset()"));
		assertTrue("and ends the battery stop", hisBlock.contains("stoppedByBattery = false"));

		int retry = service.indexOf("private void retryConnection()");
		assertTrue("the automatic retry is there", retry >= 0);
		String retryBlock = service.substring(retry,
			service.indexOf("private void stopRecordingByUser", retry));
		assertFalse("and it does not start them again",
			retryBlock.contains("readiness().reset()"));
		assertFalse("nor end the battery stop", retryBlock.contains("stoppedByBattery = false"));
		assertTrue("it reconnects through the same call", retryBlock.contains("startConnection("));

		int start = service.indexOf("private void startConnection(");
		String startBlock = service.substring(start, service.indexOf("private void ", start + 40));
		assertFalse("and the connection itself resets nothing",
			startBlock.contains("readiness().reset()"));
	}

	private static String source() throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/TripService.java");
		if (!file.exists())
		{
			file = new File("androbd/" + file.getPath());
		}
		assertTrue("the service is there: " + file.getAbsolutePath(), file.exists());
		return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
	}
}
