package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * G5: "Lamp on (1 code)" and "Lamp on (12 codes)".
 * <p>
 * The moment list said "Lamp on(12 codes)": no space, and the same word for one
 * code and for twelve. The words now come from a plural, in English and in Arabic.
 */
public class MarkWordsTest
{
	@Test
	public void theWordsHaveASpaceAndTheRightNumber()
	{
		GraphLabels labels = new GraphLabels();
		labels.lampOn = "Lamp on";
		labels.codesUp = "Code count went up";
		labels.pluralCodes = new GraphLabels.Codes()
		{
			@Override
			public String forCount(int numCodes)
			{
				return numCodes == 1 ? "(1 code)" : "(" + numCodes + " codes)";
			}
		};
		TripMark one = TripMark.lampOn(1000L, false, 1);
		TripMark many = TripMark.lampOn(2000L, false, 12);
		assertEquals("Lamp on (1 code)", labels.describe(one));
		assertEquals("Lamp on (12 codes)", labels.describe(many));
	}

	@Test
	public void bothLanguagesHaveTheirPlurals() throws IOException
	{
		for (String path : new String[]{"src/main/res/values/strings.xml",
			"src/main/res/values-ar/strings.xml"})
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
			assertTrue("the resource " + path + " was found", file != null);
			String text = new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
			assertTrue(path + " has the plural", text.contains("<plurals name=\"graph_codes\">"));
			assertTrue(path + " has the one form", text.contains("quantity=\"one\""));
			assertTrue(path + " has the other form", text.contains("quantity=\"other\""));
			assertTrue(path + " no longer has a single word for every count",
				!text.contains("<string name=\"graph_codes\">"));
		}
	}
}
