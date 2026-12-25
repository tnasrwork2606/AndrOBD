package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * R9: the message check stops with the page.
 * <p>
 * The one-second check which shows the stall message was posted from onResume and
 * never removed, so it kept running after the page was gone. The page cannot be
 * built without a phone, so its two lifecycle methods are checked where they are
 * written.
 */
public class MessageCheckLifecycleTest
{
	private String activity() throws IOException
	{
		File file = null;
		for (String candidate : new String[]{
			"androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java",
			"src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java",
			"../androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java"})
		{
			if (new File(candidate).isFile())
			{
				file = new File(candidate);
				break;
			}
		}
		assertTrue("the page was found", file != null);
		return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
	}

	/** the body of one lifecycle method */
	private String body(String source, String signature)
	{
		int start = source.indexOf(signature);
		assertTrue(signature + " is there", start > 0);
		int end = source.indexOf("\n    }", start);
		return source.substring(start, end);
	}

	@Test
	public void theCheckStopsWhenThePageIsPaused() throws IOException
	{
		String paused = body(activity(), "protected void onPause()");
		assertTrue("onPause removes the message check: " + paused,
			paused.contains("removeCallbacks(messageCheck)"));
	}

	@Test
	public void theCheckStopsWhenThePageIsDestroyed() throws IOException
	{
		String destroyed = body(activity(), "protected void onDestroy()");
		assertTrue("onDestroy removes the message check: " + destroyed,
			destroyed.contains("removeCallbacks(messageCheck)"));
	}
}
