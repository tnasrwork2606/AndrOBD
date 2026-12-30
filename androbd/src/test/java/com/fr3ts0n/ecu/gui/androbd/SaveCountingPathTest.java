/*
 * Yaris Monitor - what a new trip starts with, and what the answers per second count
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * His review of 1383992a, point 3b and 3c, on the path the app really takes. The
 * trip store needs the phone's database, so what can be checked here is that its own
 * two lines are there: a new trip clears the save rule of the trip before it, and
 * every answer is counted whether or not it is written down.
 */
public class SaveCountingPathTest
{
	private static final long START = 1_700_000_000_000L;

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

	private static String tripStore()
	{
		return source("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/TripStore.java");
	}

	/** @return the text of the method which starts where this signature starts */
	private static String method(String text, String signature)
	{
		int from = text.indexOf(signature);
		assertTrue(signature + " is in the store", from >= 0);
		int to = text.indexOf("\n\t}", from);
		return text.substring(from, to < 0 ? text.length() : to);
	}

	/**
	 * Point 3b: the windows of the trip before it are not this trip's. Without this
	 * only the first trip of a session kept its readings around a fault.
	 */
	@Test
	public void aNewTripClearsTheSaveRuleOfTheTripBefore()
	{
		String start = method(tripStore(),
			/* his A after b14: the trip row now takes the car it belongs to as well, so the
			   signature the body is read from has one more argument; what is asserted about
			   the body is unchanged */
			"public synchronized long startTrip(long timestampMs, String protocol, String adapter,");
		assertTrue("the save rule is cleared when a trip starts: " + start,
			start.contains("saveThrottle.reset()"));
	}

	/** and the rule really starts again: the fault window opens once per trip */
	@Test
	public void theSaveRuleStartsAgainForTheNextTrip()
	{
		SaveThrottle throttle = new SaveThrottle();
		assertTrue("the first trip opens the window of its fault",
			throttle.openFaultWindow(START));
		// the trip ends, the next one starts
		throttle.reset();
		assertTrue("the next trip opens the window of its own fault",
			throttle.openFaultWindow(START + 60L * 60L * 1000L));
	}

	/**
	 * Point 3a: a reading which is not written now is held, and the readings held
	 * around a mark are written when the mark comes. Without this the minute before a
	 * mark or a fault was lost, which is one of the three errors he found.
	 */
	@Test
	public void theReadingsAroundAMarkAreWrittenWhenTheMarkComes()
	{
		String add = method(tripStore(),
			"public synchronized void addReading(long timestampMs, int pid, int ofs, double value)");
		assertTrue("a reading which is not written now is held: " + add,
			add.contains("saveWindow.offer(reading)"));
		String mark = method(tripStore(), "public synchronized long addMark(TripMark mark)");
		assertTrue("the readings held around the mark are written when it comes: " + mark,
			mark.contains("saveWindow.moment(mark.tsMs)"));
		String start = method(tripStore(),
			/* his A after b14: the trip row now takes the car it belongs to as well, so the
			   signature the body is read from has one more argument; what is asserted about
			   the body is unchanged */
			"public synchronized long startTrip(long timestampMs, String protocol, String adapter,");
		assertTrue("and a new trip starts with nothing held: " + start,
			start.contains("saveWindow.reset()"));
	}

	/**
	 * His second fix after cee5254b: only the first fault of a trip writes the readings
	 * held around it; a second fault of the same trip writes nothing.
	 */
	@Test
	public void onlyTheFirstFaultOfATripWritesTheHeldReadings()
	{
		String mark = method(tripStore(), "public synchronized long addMark(TripMark mark)");
		assertTrue("the result of the fault window is kept: " + mark,
			mark.contains("windowOpened = saveThrottle.openFaultWindow(mark.tsMs)"));
		assertTrue("and the held readings are written only when it opened: " + mark,
			mark.contains("windowOpened"));
		assertTrue("the held readings of a fault which did not open a window are none: "
			+ mark, mark.contains("? saveWindow.moment(mark.tsMs) : new SaveWindow.Kept[0]"));
	}

	/**
	 * Point 3c: nTotal counts every answer, as b13 did, so the answers per second on
	 * the Trips page do not fall when fewer rows are written down.
	 */
	@Test
	public void everyAnswerIsCountedAndNotOnlyTheSavedOne()
	{
		String add = method(tripStore(),
			"public synchronized void addReading(long timestampMs, int pid, int ofs, double value)");
		int counted = add.indexOf("nTotal++;");
		int saved = add.indexOf("if (saveThrottle.shouldSave(");
		assertTrue("the answer is counted: " + add, counted >= 0);
		assertTrue("the saving rule is asked: " + add, saved >= 0);
		assertTrue("the answer is counted before the saving rule decides, so every "
			+ "answer is counted: " + add, counted < saved);
	}
}
