package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * The car question is closed with its page, and the store follows the demo mode.
 * <p>
 * His review: the dialog was kept in a static field and nothing closed it when its
 * page was destroyed, so after a rotation the new page dismissed a dialog of a
 * destroyed page and Android could throw "View not attached to window manager".
 * The dialog's own context is themed, so comparing it with the page never matched.
 */
public class CarQuestionRotationTest
{
	private static final String PACKAGE = "androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/";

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

	private static int at(String text, String what)
	{
		int index = text.indexOf(what);
		assertTrue("not found: " + what, index >= 0);
		return index;
	}

	@Test
	public void thePageIsRememberedAndTheQuestionClosedWithIt()
	{
		String dialog = source(PACKAGE + "CarQuestionDialog.java");
		assertTrue("the page is kept next to the dialog",
			dialog.contains("private static Activity shownPage"));
		assertTrue("and it can be closed for that page",
			dialog.contains("public static void dismissFor(Activity activity)"));
		assertTrue("the dialog is dismissed there", dialog.contains("question.dismiss();"));
		assertTrue("the page is compared with the one which asked",
			dialog.contains("shownPage == activity"));
		assertEquals("and not with the dialog's own context", -1,
			dialog.indexOf("shown.getContext()"));
		int dismiss = at(dialog, "question.setOnDismissListener");
		assertTrue("the page is forgotten with the dialog",
			dialog.substring(dismiss).contains("shownPage = null;"));
	}

	@Test
	public void bothPagesCloseTheQuestionWhenTheyPause()
	{
		String main = source(PACKAGE + "MainActivity.java");
		int pause = at(main, "protected void onPause()");
		assertTrue("the main page closes it", main.substring(pause).contains(
			"CarQuestionDialog.dismissFor(this);"));
		String trips = source(PACKAGE + "TripsActivity.java");
		int tripsPause = at(trips, "protected void onPause()");
		assertTrue("and so does the trips page", trips.substring(tripsPause).contains(
			"CarQuestionDialog.dismissFor(this);"));
	}

	@Test
	public void theStoreFollowsTheDemoMode()
	{
		String main = source(PACKAGE + "MainActivity.java");
		assertTrue("the store knows its database",
			main.contains("carQuestionStore.isDemo() != demoQuestion"));
		int replace = at(main, "carQuestionStore.close();");
		int create = main.lastIndexOf("carQuestionStore = new TripStore(this, demoQuestion);");
		assertTrue("the old one is closed and the right one opened", replace < create);
	}
}
