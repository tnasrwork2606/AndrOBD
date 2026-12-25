package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * G3: the status bar follows the theme.
 * <p>
 * In the light theme the clock and the battery icons were white on a light bar on
 * the trip graph and on the OBD Data page. Every screen with a top bar asks
 * ScreenChrome now, and the cockpit, which is always dark, keeps light icons.
 */
public class StatusBarThemeTest
{
	private String read(String name) throws IOException
	{
		File file = null;
		for (String candidate : new String[]{
			"androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/" + name,
			"src/main/java/com/fr3ts0n/ecu/gui/androbd/" + name,
			"../androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/" + name})
		{
			if (new File(candidate).isFile())
			{
				file = new File(candidate);
				break;
			}
		}
		assertTrue("the source " + name + " was found", file != null);
		return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
	}

	@Test
	public void everyScreenWithATopBarAsksTheChrome() throws IOException
	{
		for (String name : new String[]{"MainActivity.java", "TripGraphActivity.java",
			"TripsActivity.java", "FuelFillActivity.java"})
		{
			String source = read(name);
			assertTrue(name + " asks for the status bar to follow the theme",
				source.contains("ScreenChrome.applyStatusBar(this)"));
		}
	}

	@Test
	public void theCockpitKeepsItsLightIcons() throws IOException
	{
		// the cockpit is always dark and hides the bar: its icons must stay light
		String source = read("CockpitActivity.java");
		assertFalse("the cockpit does not ask for dark icons",
			source.contains("applyStatusBar(this)"));
	}
}
