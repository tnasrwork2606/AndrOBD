package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * G4: the connect icon takes the theme's icon colour.
 * <p>
 * In the light theme the clock and the battery icons were white on a light bar, on
 * the trip graph and on the OBD Data page, and the plug icon was almost white
 * there too. Both screens ask ScreenChrome now, and the connection icons take the
 * theme's icon colour, as the three-dot menu does.
 */
public class ConnectIconTintTest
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
	public void theConnectionIconsTakeTheThemesIconColour() throws IOException
	{
		String source = read("MainActivity.java");
		assertTrue("the connect icon is tinted like the menu icon",
			source.contains("tintConnectionIcons(menu)"));
		assertTrue("with the theme's own icon colour",
			source.contains("android.R.attr.colorControlNormal"));
		assertFalse("and not with a fixed colour", source.contains("0xFFE8EAED"));
	}
}
