/*
 * Yaris Monitor - every way a car can fail to be recognised ends in the question
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * His point 4 after b14: "Still no question in takeFingerprint() when SupportedPids has
 * something, but the 0100 answer of the engine or the protocol is missing, or CarFingerprint.of()
 * returns null. The first two clear taken and try again for ever, the third returns silently.
 * After FINGERPRINT_WAIT_MS all of them must ask me."
 */
public class FingerprintWaitTest
{
	private static final long FIRST = 1_700_000_000_000L;

	@Test
	public void theQuestionComesAfterTheWait()
	{
		assertFalse("just after the first try the app keeps trying",
			FingerprintWait.askNow(FIRST + 1000L, FIRST));
		assertFalse("still trying at the end of the wait",
			FingerprintWait.askNow(FIRST + FingerprintWait.WAIT_MS, FIRST));
		assertTrue("and it asks once the wait is over",
			FingerprintWait.askNow(FIRST + FingerprintWait.WAIT_MS + 1L, FIRST));
	}

	@Test
	public void theFirstTryHasToHaveHappened()
	{
		assertFalse("no try yet, nothing is asked",
			FingerprintWait.askNow(FIRST + 60_000L, 0L));
	}

	/** every way out of the recognition asks, and none of them returns silently */
	@Test
	public void everyWayOutAsksOrTriesAgain() throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/TripService.java");
		if (!file.exists())
		{
			file = new File("androbd/" + file.getPath());
		}
		assertTrue("the service is there: " + file.getAbsolutePath(), file.exists());
		String source = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);

		int at = source.indexOf("private void takeFingerprint()");
		assertTrue("the recognition is there", at >= 0);
		String method = source.substring(at, source.indexOf("private void askWhichCar", at));
		int asks = count(method, "noFingerprintYet();");
		assertTrue("the protocol, the 0100 answer and the fingerprint all go through the "
			+ "same question, found " + asks, asks == 3);
		assertTrue("and the question is the one which asks him",
			source.contains("askWhichCar(\"\")"));
		assertTrue("the wait is the one the recognition uses",
			source.contains("FingerprintWait.askNow("));
	}

	private static int count(String text, String needle)
	{
		int found = 0;
		int at = text.indexOf(needle);
		while (at >= 0)
		{
			found++;
			at = text.indexOf(needle, at + needle.length());
		}
		return found;
	}
}
