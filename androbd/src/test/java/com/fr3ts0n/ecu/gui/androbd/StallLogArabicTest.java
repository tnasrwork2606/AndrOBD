package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * R10: the stall log speaks Arabic too.
 * <p>
 * Every text of the app has an Arabic one, and the stall log was added without
 * them, so an Arabic phone showed the English words.
 */
public class StallLogArabicTest
{
	private String read(String path) throws IOException
	{
		File file = null;
		for (String candidate : new String[]{"androbd/" + path, path, "../androbd/" + path})
		{
			if (new File(candidate).isFile())
			{
				file = new File(candidate);
				break;
			}
		}
		assertTrue("the file " + path + " was found", file != null);
		return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
	}

	@Test
	public void everyStallLogTextHasAnArabicOne() throws IOException
	{
		String english = read("src/main/res/values/strings.xml");
		String arabic = read("src/main/res/values-ar/strings.xml");
		for (String name : new String[]{"stall_log_title", "stall_log_summary",
			"stall_log_empty", "copy"})
		{
			assertTrue("the English text " + name + " is there",
				english.contains("name=\"" + name + "\""));
			assertTrue("and its Arabic one: " + name,
				arabic.contains("name=\"" + name + "\""));
		}
	}

	@Test
	public void theArabicTextIsArabic() throws IOException
	{
		String arabic = read("src/main/res/values-ar/strings.xml");
		int start = arabic.indexOf("name=\"stall_log_title\"");
		assertTrue(start > 0);
		String line = arabic.substring(start, arabic.indexOf("</string>", start));
		boolean hasArabic = false;
		for (char c : line.toCharArray())
		{
			if (c >= 0x0600 && c <= 0x06FF)
			{
				hasArabic = true;
			}
		}
		assertTrue("the title is written in Arabic: " + line, hasArabic);
	}
}
