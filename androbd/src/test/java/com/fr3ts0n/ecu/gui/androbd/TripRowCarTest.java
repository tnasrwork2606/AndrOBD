/*
 * Yaris Monitor - the Trips row says which car, and "this car" is the trip's car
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
 * His point 3 after the push. The row of a trip whose car is not known yet has to say
 * "Car not known yet" in the row itself, and the picker of "Move to another car" has to
 * mark the car of the trip, not the car which happens to be chosen - a pick of the chosen
 * car did nothing at all, because the code compared with the chosen car.
 */
public class TripRowCarTest
{
	private static String source(String name) throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/" + name);
		if (!file.exists())
		{
			file = new File("androbd/" + file.getPath());
		}
		assertTrue("the source is there: " + file.getAbsolutePath(), file.exists());
		return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
	}

	@Test
	public void aRowWithNoCarSaysSo()
	{
		assertEquals("the row of a trip whose car is not known yet",
			"Car not known yet", TripListAdapter.rowCarText(null));
		assertEquals("and an empty name is the same", "Car not known yet",
			TripListAdapter.rowCarText("  "));
		assertEquals("a trip with a car shows its name", "Yaris",
			TripListAdapter.rowCarText("Yaris"));
	}

	@Test
	public void theRowShowsItsCar() throws IOException
	{
		String adapter = source("TripListAdapter.java");
		assertTrue("the row text carries the car of the trip",
			adapter.contains("detail.append(rowCarText(row.carName))"));
	}

	@Test
	public void theRowCarriesItsCar() throws IOException
	{
		String store = source("TripStore.java");
		assertTrue("the row has the car", store.contains("public long carId;"));
		assertTrue("and its name", store.contains("public String carName;"));
		assertTrue("the list reads the car of the trip", store.contains("n_total, car_id"));
		assertTrue("and fills the name from it", store.contains("row.carName = carName(row.carId);"));
	}

	@Test
	public void thisCarIsTheCarOfTheTrip() throws IOException
	{
		String activity = source("TripsActivity.java");
		int at = activity.indexOf("private void askWhichCar");
		assertTrue("the picker is there", at > 0);
		String body = activity.substring(at, activity.indexOf("private void askCarIfPending", at));
		assertTrue("the picker marks the car of the trip",
			body.contains("store.carIdOfTrip(tripId)"));
		assertTrue("and not the car which is chosen", !body.contains("store.selectedCarId()"));
	}
}
