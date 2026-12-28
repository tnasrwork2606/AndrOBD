package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * The car question closes itself, and only one of them is on the screen.
 * <p>
 * His review: the list is now a view of its own, so the dialog does not close by
 * itself after a choice; it must close on a choice on both pages, and when "Add a
 * car" opens the cars page, and come back with the new car afterwards. Two of them
 * must never be stacked. MainActivity also opened a store for it and never closed
 * it.
 * <p>
 * The dialog is an Android class, so the check is on the source; what the dialog
 * does with the answer is TripService's and is tested there.
 */
public class CarQuestionOnceTest
{
	private static String source(String path)
	{
		File file = new File(path);
		if (!file.isFile())
		{
			file = new File("../" + path);
		}
		try
		{
			return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
		}
		catch (java.io.IOException failure)
		{
			throw new IllegalStateException("cannot read " + file.getAbsolutePath(), failure);
		}
	}

	private static String dialog()
	{
		return source("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/CarQuestionDialog.java");
	}

	private static int at(String text, String what)
	{
		int index = text.indexOf(what);
		assertTrue("not found: " + what, index >= 0);
		return index;
	}

	@Test
	public void aChoiceClosesTheQuestion()
	{
		String text = dialog();
		int dismiss = at(text, "dialog[0].dismiss();");
		int answer = at(text, "TripService.answerCarQuestion(");
		assertTrue("the question is closed before the answer is written", dismiss < answer);
	}

	@Test
	public void openingTheCarsPageClosesItToo()
	{
		String text = dialog();
		int dismiss = at(text, "dialog[0].dismiss();");
		int cars = at(text, "new Intent(activity, CarsActivity.class)");
		assertTrue("the cars page is opened after the question was closed", dismiss < cars);
	}

	@Test
	public void twoQuestionsAreNeverStacked()
	{
		String text = dialog();
		assertTrue("one question is remembered", text.contains("private static AlertDialog shown"));
		assertTrue("and it can be asked about", text.contains("public static boolean isShowing()"));
		int guard = at(text, "if (isShowing())");
		int build = at(text, "new AlertDialog.Builder(activity)");
		assertTrue("the check comes before another dialog is built", guard < build);
		assertTrue("and the page in front takes it over",
			text.contains("shown.dismiss();"));
	}

	@Test
	public void mainActivityClosesTheStoreItOpenedForTheQuestion()
	{
		String text = source("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java");
		assertTrue("the store is kept", text.contains("private TripStore carQuestionStore"));
		int start = at(text, "protected void onDestroy()");
		String destroy = text.substring(start);
		assertTrue("and closed with the page", destroy.contains("carQuestionStore.close();"));
		assertEquals("the question no longer opens a store of its own every time", -1,
			text.indexOf("CarQuestionDialog.show(this, new TripStore("));
	}
}
