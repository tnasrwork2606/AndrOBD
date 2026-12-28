package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The cars page has to be reachable: a visible button on the Trips page, which
 * has no action bar, and an entry in the main menu.
 */
public class CarsReachableTest
{
	private static final String TRIPS = "src/main/res/layout/activity_trips.xml";
	private static final String MENU = "src/main/res/menu/main.xml";

	private static String read(String path) throws IOException
	{
		File file = new File(path);
		if (!file.isFile())
		{
			file = new File("androbd/" + path);
		}
		return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
	}

	@Test
	public void theTripsPageHasAVisibleWayToTheCars() throws IOException
	{
		String xml = read(TRIPS);
		assertTrue("the cars button is in the Trips layout", xml.contains("trips_cars"));
		assertTrue("it is a button with the cars label",
			xml.contains("android:text=\"@string/yaris_cars\""));
	}

	@Test
	public void theMainMenuHasTheCars() throws IOException
	{
		String xml = read(MENU);
		assertTrue("the cars entry is in the main menu", xml.contains("action_cars"));
		assertTrue(xml.contains("android:title=\"@string/yaris_cars\""));
	}
}
