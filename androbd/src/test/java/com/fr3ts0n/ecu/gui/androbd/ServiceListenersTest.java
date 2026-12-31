/*
 * Yaris Monitor - a service which ends takes its listeners with it
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * His point 7 after b14: onDestroy() removed the status and the refused listeners, but not the
 * car ready and the give up listeners, so an old service could write double log lines and start
 * its old recorder. All four are removed now, and a trip which waited for its car stops waiting.
 */
public class ServiceListenersTest
{
	private static final String[] LISTENERS = {"statusListener", "refusedListener",
		"carReadyListener", "giveUpListener"};

	@Test
	public void everyListenerWhichWasAddedIsRemovedAgain() throws IOException
	{
		String source = serviceSource();
		for (String listener : LISTENERS)
		{
			assertEquals("added once: " + listener, 1,
				count(source, "addPropertyChangeListener(" + listener + ")"));
			assertEquals("and removed once: " + listener, 1,
				count(source, "removePropertyChangeListener(" + listener + ")"));
		}
	}

	@Test
	public void aTripStopsWaitingWhenTheServiceEnds() throws IOException
	{
		String source = serviceSource();
		int at = source.indexOf("public void onDestroy()");
		assertTrue("the end of the service is there", at >= 0);
		String end = source.substring(at, source.indexOf("public IBinder onBind", at));
		assertTrue("the waiting trip is cleared", end.contains("tripWaitingForCar = false"));
	}

	private static String serviceSource() throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/TripService.java");
		if (!file.exists())
		{
			file = new File("androbd/" + file.getPath());
		}
		assertTrue("the service is there: " + file.getAbsolutePath(), file.exists());
		return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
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
