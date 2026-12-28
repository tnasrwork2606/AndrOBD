package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * The pages still show the readings when the database does not open.
 * <p>
 * His review: LiveValues was filled only while the recorder ran, and a database
 * which would not open took the listener away and stopped the tick, so the data
 * list worked but both cockpit pages showed nothing.
 */
public class ReadingsWithoutDatabaseTest
{
	private static final String PACKAGE = "androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/";

	private static String source(String path)
	{
		File file = new File(path);
		if (!file.isFile())
		{
			file = new File("../" + path);
		}
		try
		{
			return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
		}
		catch (java.io.IOException failure)
		{
			throw new IllegalStateException("cannot read " + file.getAbsolutePath(), failure);
		}
	}

	private static int at(String text, String what)
	{
		int index = text.indexOf(what);
		assertTrue("not found: " + what, index >= 0);
		return index;
	}

	@Test
	public void theListenerStaysWhenTheDatabaseDoesNotOpen()
	{
		String recorder = source(PACKAGE + "TripRecorder.java");
		int start = at(recorder, "public void start()");
		String body = recorder.substring(start, at(recorder.substring(start), "\n\t}\n") + start);
		assertTrue("the database which will not open is caught",
			body.contains("catch (TripStore.Unavailable"));
		assertEquals("and the listener is not taken away", -1,
			body.indexOf("setPidDataListener(null)"));
		assertTrue("the recorder knows the database is down", body.contains("databaseDown = true"));
	}

	@Test
	public void theReadingsAreShownBeforeTheDatabaseIsAsked()
	{
		String recorder = source(PACKAGE + "TripRecorder.java");
		int start = at(recorder, "public void onPidData(");
		String body = recorder.substring(start, at(recorder.substring(start), "\n\t}\n") + start);
		int live = at(body, "LiveValues.put(");
		int down = at(body, "if (databaseDown)");
		assertTrue("the reading reaches the pages first", live < down);
		assertTrue("and nothing is queued while the database is down",
			body.substring(down).contains("continue;"));
	}

	@Test
	public void theTickGoesOnWithoutTheStore()
	{
		String recorder = source(PACKAGE + "TripRecorder.java");
		int start = at(recorder, "public void tick(long now)");
		String body = recorder.substring(start, at(recorder.substring(start), "\n\t}\n") + start);
		int down = at(body, "if (databaseDown)");
		int store = at(body, "store.");
		assertTrue("the store is not touched when the database is down", down < store);
		assertTrue("but the page is still told", body.substring(down).contains("publish(now)"));
	}

	@Test
	public void theServiceDoesNotStopTheTick()
	{
		String service = source(PACKAGE + "TripService.java");
		int start = at(service, "private void onTick()");
		String body = service.substring(start, at(service.substring(start), "\n\t}\n") + start);
		int keep = at(body, "keepLiveData(now)");
		int tick = at(body, "recorder.tick(now)");
		assertTrue("the recorder is ticked after the link is kept", keep < tick);
		assertEquals("and nothing returns between them", -1,
			body.substring(keep, tick).indexOf("return;"));
	}
}
