package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * R4: the OBD Data list follows the theme.
 * <p>
 * The list set a fixed light grey on its three texts, which is almost invisible
 * in the app's light theme. The layout already asks the theme for its colours, so
 * the list must keep them, and only grey a reading which is not live, on the
 * theme's secondary colour.
 * <p>
 * The list itself cannot be built without a phone, so what it does with colours
 * is checked where it is written, together with the layout it inflates.
 */
public class LightThemeTextTest
{
	private static File find(String path)
	{
		for (String candidate : new String[]{"androbd/" + path, path, "../androbd/" + path})
		{
			File file = new File(candidate);
			if (file.isFile())
			{
				return file;
			}
		}
		return null;
	}

	private static String read(String path) throws IOException
	{
		File file = find(path);
		assertTrue("the source " + path + " was found", file != null);
		return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
	}

	@Test
	public void theListKeepsTheThemesOwnColours() throws IOException
	{
		String adapter = read("src/main/java/com/fr3ts0n/ecu/gui/androbd/ObdItemAdapter.java");
		assertFalse("no fixed light text colour in the list",
			adapter.contains("0xFFE8EAED"));
		assertFalse("and no fixed grey either", adapter.contains("0xFF9AA0A6"));
		assertTrue("a live reading keeps the colour its view was given",
			adapter.contains("holder.valueColor"));
		assertTrue("a reading which is not live takes the theme's secondary colour",
			adapter.contains("android.R.attr.textColorSecondary"));
	}

	@Test
	public void theLayoutAsksTheThemeForItsColours() throws IOException
	{
		String layout = read("src/main/res/layout/obd_item.xml");
		assertTrue("the description uses the theme's secondary colour",
			layout.contains("?android:attr/textColorSecondary"));
		assertTrue("the value uses the theme's primary colour",
			layout.contains("?android:attr/textColorPrimary"));
	}

	@Test
	public void theCockpitStaysDark() throws IOException
	{
		// the cockpit pages are always dark, so their own colours stay
		String cockpit = read("src/main/java/com/fr3ts0n/ecu/gui/androbd/CockpitViewBase.java");
		assertTrue("the cockpit keeps its dark text",
			cockpit.contains("COLOR_TEXT"));
	}
}
