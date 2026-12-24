package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Items 13, 14 and 17 of his review: the words of the graph follow the language
 * of the phone, the names of the variables come from the resources and not from
 * a fixed Arabic list, the moment which was just marked says it was saved with
 * its time, and the numbers are Western digits in both languages.
 * <p>
 * The files the app ships are read as text, so the check runs without a phone
 * and against the real resources.
 */
public class GraphTextResourceTest
{
	private static final File ENGLISH = new File("src/main/res/values/strings.xml");
	private static final File ARABIC = new File("src/main/res/values-ar/strings.xml");
	private static final File ACTIVITY = new File(
		"src/main/java/com/fr3ts0n/ecu/gui/androbd/TripGraphActivity.java");
	private static final File LABELS = new File(
		"src/main/java/com/fr3ts0n/ecu/gui/androbd/GraphLabels.java");

	/** the PIDs the graph can draw */
	private static final String[] PIDS = {"01", "04", "05", "06", "07", "0c", "0d", "0e",
		"0f", "10", "11", "14", "15", "42", "45", "47", "49", "4a", "4c", "dtp"};

	private String read(File file) throws IOException
	{
		File found = file;
		if (!found.exists())
		{
			found = new File("androbd/" + file.getPath());
		}
		assertTrue("the file is there: " + found.getAbsolutePath(), found.exists());
		return new String(Files.readAllBytes(found.toPath()), Charset.forName("UTF-8"));
	}

	private static String value(String xml, String name)
	{
		Matcher matcher = Pattern.compile(
			"<string name=\"" + Pattern.quote(name) + "\"[^>]*>(.*?)</string>",
			Pattern.DOTALL).matcher(xml);
		return matcher.find() ? matcher.group(1) : null;
	}

	@Test
	public void everyVariableHasANameAndAUnitInBothLanguages() throws IOException
	{
		String english = read(ENGLISH);
		String arabic = read(ARABIC);
		for (String pid : PIDS)
		{
			assertTrue("graph_var_" + pid + " is in the English strings",
				value(english, "graph_var_" + pid) != null);
			assertTrue("graph_var_" + pid + " is in the Arabic strings",
				value(arabic, "graph_var_" + pid) != null);
			assertFalse("the English name is not empty",
				value(english, "graph_var_" + pid).trim().length() == 0);
			assertFalse("the Arabic name is not empty",
				value(arabic, "graph_var_" + pid).trim().length() == 0);
		}
		for (String unit : new String[]{"pct", "deg", "gps"})
		{
			assertTrue("graph_unit_" + unit + " is in both languages",
				value(english, "graph_unit_" + unit) != null
					&& value(arabic, "graph_unit_" + unit) != null);
		}
	}

	@Test
	public void theNamesOfTheVariablesAreNotFixedInOneLanguage() throws IOException
	{
		// the screen reads them from the resources
		String activity = read(ACTIVITY);
		assertTrue("the graph takes its names from the resources",
			activity.contains("R.string.graph_var_01")
				&& activity.contains("R.string.graph_var_0d"));
		assertTrue("and its units too", activity.contains("R.string.cockpit_kmh"));
		// and the fixed Arabic list is gone from GraphLabels
		String labels = read(LABELS);
		assertFalse("no variable name is written inside the code",
			labels.contains("السرعة") || labels.contains("حرارة المياه")
				|| labels.contains("دوران المحرك"));
	}

	@Test
	public void theWordsHeAskedForAreThereInBothLanguages() throws IOException
	{
		String english = read(ENGLISH);
		String arabic = read(ARABIC);
		for (String name : new String[]{"graph_seen_later", "graph_add_note",
			"graph_note_hint", "graph_note_saved", "graph_mark_saved", "graph_too_many"})
		{
			assertTrue(name + " is in the English strings", value(english, name) != null);
			assertTrue(name + " is in the Arabic strings", value(arabic, name) != null);
		}
		// the moment which was just marked says when it was marked
		assertTrue("the saved moment carries its time",
			value(english, "graph_mark_saved").contains("%1$s"));
		assertTrue(value(arabic, "graph_mark_saved").contains("%1$s"));
		// the explanation of a moment which was seen later is its own sentence
		assertTrue("the seen later explanation is shown with the moments",
			value(english, "graph_seen_later").length() > 30);
	}

	@Test
	public void theNumbersAreWesternDigitsInBothLanguages() throws IOException
	{
		String arabic = read(ARABIC);
		String tooMany = value(arabic, "graph_too_many");
		for (int i = 0; i < tooMany.length(); i++)
		{
			char c = tooMany.charAt(i);
			assertFalse("graph_too_many uses Western digits, found " + c,
				c >= '\u0660' && c <= '\u0669');
		}
		assertTrue("and it does carry a number", tooMany.contains("6"));
	}

	@Test
	public void theNoteOfAMomentIsStoredWithTheMoment()
	{
		// item 14: withNote() was never used, so a note had nowhere to go
		TripMark mark = TripMark.manual(1_700_000_000_000L);
		TripMark withNote = mark.withNote("دواسة مضغوطة والعربية واقفة");
		assertEquals("the note is on the moment", "دواسة مضغوطة والعربية واقفة",
			withNote.note);
		assertEquals("and the moment is the same one", mark.tsMs, withNote.tsMs);
		assertEquals("a moment without a note says nothing", "",
			mark.note == null ? "" : mark.note);
	}
}
