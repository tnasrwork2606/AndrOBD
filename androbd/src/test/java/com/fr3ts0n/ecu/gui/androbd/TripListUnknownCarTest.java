/*
 * Yaris Monitor - a trip whose car is not known yet is in the Trips page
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
 * His point 1 after b14: "A trip without a car disappears." startTrip() writes car_id 0, and
 * listTrips() asked for the selected car only, so such a trip was in no list and "Move to
 * another car" could not reach it. The list asks for the selected car or for no car now.
 * <p>
 * The query is checked here, and the same query is run against a real SQLite database by the
 * script in the report, because these JVM tests have no SQLite engine.
 */
public class TripListUnknownCarTest
{
	@Test
	public void theListAsksForTheChosenCarOrForNoCar()
	{
		String where = TripStore.TRIP_LIST_WHERE.toUpperCase(java.util.Locale.US);
		assertTrue("only closed trips are listed: " + where, where.contains("CLOSED = 1"));
		assertTrue("the chosen car: " + where, where.contains("CAR_ID = ?"));
		assertTrue("and a trip whose car is not known yet: " + where,
			where.contains("CAR_ID = 0"));
	}

	@Test
	public void theTripsPageUsesThatList() throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/TripStore.java");
		if (!file.exists())
		{
			file = new File("androbd/" + file.getPath());
		}
		assertTrue("the store is there: " + file.getAbsolutePath(), file.exists());
		String source = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
		assertTrue("the Trips page's query uses the rule",
			source.contains("WHERE \" + TRIP_LIST_WHERE"));
		assertTrue("and the old car-only query is gone",
			!source.contains("WHERE closed = 1 AND car_id = ?\\\""));
	}

	@Test
	public void aTripWithNoCarIsNamedAsSuch()
	{
		assertEquals("the name of a trip whose car is not known yet",
			"Car not known yet", TripStore.CAR_NOT_KNOWN);
	}
}
