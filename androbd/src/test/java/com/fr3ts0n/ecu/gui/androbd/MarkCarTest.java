/*
 * Yaris Monitor - a mark and a log line belong to the car of their trip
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
 * His point 3 after the eight: addMark() and logEvent() wrote no car_id, and the schema has
 * "car_id INTEGER NOT NULL DEFAULT 1", so a mark made in a recognised BMW trip was saved under
 * the Yaris - and moveTripToCar() only repairs what was saved before the move.
 * <p>
 * The statements are checked here and run against a real SQLite database by the script in the
 * report, because these JVM tests have no SQLite engine.
 */
public class MarkCarTest
{
	@Test
	public void aMarkAndALogLineCarryTheCarOfTheirTrip() throws IOException
	{
		String store = source();
		for (String method : new String[]{"public synchronized void logEvent(",
			"public synchronized long addMark("})
		{
			int at = store.indexOf(method);
			assertTrue("the method is there: " + method, at >= 0);
			String body = store.substring(at, store.indexOf("\n\t}\n", at));
			assertTrue(method + " writes the car of its trip: " + body,
				body.contains("values.put(\"car_id\", Long.valueOf(carOfTheRunningTrip()))"));
		}
	}

	@Test
	public void theCarIsTheOneOfTheRunningTrip() throws IOException
	{
		String store = source();
		int at = store.indexOf("private long carOfTheRunningTrip()");
		assertTrue("the rule is there", at >= 0);
		String body = store.substring(at, store.indexOf("\n\t}\n", at));
		assertTrue("it asks the trip which is running", body.contains("getTripId()"));
		assertTrue("and the car of that trip", body.contains("carIdOfTrip(tripId)"));
		assertTrue("no trip, no car", body.contains("return tripId > 0L ?"));
	}

	/** a fault first seen in a trip with no car follows the trip when he answers */
	@Test
	public void aFaultOfATripWithNoCarFollowsTheTrip() throws IOException
	{
		String store = source();
		int at = store.indexOf("public synchronized void moveTripToCar(");
		assertTrue("the move is there", at >= 0);
		String body = store.substring(at, store.indexOf("public synchronized", at + 40));
		assertTrue("the codes of the trip are moved also when the trip had no car",
			body.contains("if (oldCar != carId)"));
		assertTrue("the old rule which skipped them is gone",
			!body.contains("if (oldCar > 0 && oldCar != carId)"));
	}

	private static String source() throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/TripStore.java");
		if (!file.exists())
		{
			file = new File("androbd/" + file.getPath());
		}
		assertTrue("the store is there: " + file.getAbsolutePath(), file.exists());
		return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
	}
}
