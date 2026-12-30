/*
 * Yaris Monitor - every dialog gets a builder of its own
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * His point 5 after b14: one builder was kept for the whole screen, so a title, a message
 * or an icon of a dialog which had already been shown could still be set on the next one.
 * <p>
 * This is a source check, and it says so: an AlertDialog needs an Android runtime, and the
 * project has no instrumentation harness for one, so the rule is checked where it lives -
 * no shared builder field, and no dialog shown without a builder of its own.
 */
public class OneDialogBuilderTest
{
	private static String mainActivity() throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java");
		if (!file.exists())
		{
			file = new File("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java");
		}
		assertTrue("MainActivity is found at " + file.getAbsolutePath(), file.exists());
		return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
	}

	@Test
	public void noBuilderIsSharedBetweenDialogs() throws IOException
	{
		String source = mainActivity();
		assertFalse("no builder field is kept for the whole screen",
			source.contains("static AlertDialog.Builder"));
		assertFalse("and none is reused by name", source.contains("dlgBuilder"));
	}

	@Test
	public void everyDialogTakesABuilderOfItsOwn() throws IOException
	{
		String source = mainActivity();
		assertEquals("a builder is made in one place only, the factory", 1,
			count(source, "new AlertDialog.Builder"));

		int factory = source.indexOf("private AlertDialog.Builder newDialog()");
		int built = source.indexOf("new AlertDialog.Builder");
		assertTrue("and that place is the factory", factory >= 0 && built > factory);
		assertTrue("which every dialog uses", count(source, "newDialog()") >= 5);
	}

	/** @return how often that text appears */
	private static int count(String source, String text)
	{
		int count = 0;
		int at = source.indexOf(text);
		while (at >= 0)
		{
			count++;
			at = source.indexOf(text, at + text.length());
		}
		return count;
	}
}
