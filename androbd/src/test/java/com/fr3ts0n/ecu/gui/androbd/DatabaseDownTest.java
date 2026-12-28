package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * A database which will not open must not take the app down with it.
 * <p>
 * His review: TripRecorder.start calls store.open() and TripService.ensureRecorder
 * does not catch Unavailable, so the app closes at the moment he connects; the
 * fuel page and the graph use the store without a guard; and in onTick the
 * "isUnavailable" return comes before keepLiveData, so live data stops too while
 * the comment says the opposite.
 * <p>
 * The pages are Android classes, so the check here is on the source: the order of
 * the calls in onTick, the catch in the recorder, and every page which owns a
 * store. The behaviour itself is UiNoticeTest's, on the real guard.
 */
public class DatabaseDownTest
{
	private static final String PACKAGE = "androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/";
	private static final String RES = "androbd/src/main/res/";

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
	public void liveDataIsKeptWhenTheDatabaseIsNot()
	{
		String tick = source(PACKAGE + "TripService.java");
		int start = at(tick, "private void onTick()");
		String body = tick.substring(start, at(tick.substring(start), "\n\t}\n") + start);
		int keep = at(body, "keepLiveData(now)");
		int check = at(body, "TripStore.isUnavailable()");
		assertTrue("the unavailable check comes before the link is kept: live data "
				+ "would stop with the recording",
			check < keep);
		String between = body.substring(check, keep);
		assertEquals("nothing returns between the check and the link being kept", -1,
			between.indexOf("return;"));
	}

	@Test
	public void openingTheDatabaseAtConnectCannotCloseTheApp()
	{
		String recorder = source(PACKAGE + "TripRecorder.java");
		int start = at(recorder, "public void start()");
		String body = recorder.substring(start, at(recorder.substring(start), "\n\t}\n") + start);
		assertTrue("the recorder catches a database which will not open",
			body.contains("catch (TripStore.Unavailable"));
		assertTrue("and it does not leave its listener behind",
			body.contains("setPidDataListener(null)"));
	}

	@Test
	public void everyPageWhichOwnsAStoreGuardsIt()
	{
		String[] pages = {"FuelFillActivity", "TripGraphActivity", "CarsActivity",
			"TripsActivity", "SettingsActivity"};
		for (String page : pages)
		{
			String text = source(PACKAGE + page + ".java");
			assertTrue(page + " catches a database which will not open",
				text.contains("TripStore.Unavailable") || text.contains("catch (RuntimeException"));
			assertTrue(page + " says why on the page",
				text.contains("UiNotice.show(") || text.contains("R.string.stall_log_empty"));
		}
	}

	@Test
	public void theMessagesAreTheAppsOwnStringsInBothLanguages()
	{
		String english = source(RES + "values/strings.xml");
		String arabic = source(RES + "values-ar/strings.xml");
		String[] keys = {"db_not_open", "db_not_prepared", "db_copy_failed", "db_copy_mismatch"};
		for (String key : keys)
		{
			assertTrue("no English message for " + key,
				english.contains("name=\"" + key + "\""));
			assertTrue("no Arabic message for " + key,
				arabic.contains("name=\"" + key + "\""));
		}
		String guard = source(PACKAGE + "MigrationGuard.java");
		assertTrue("the guard uses the app's strings",
			guard.contains("R.string.db_not_prepared") && guard.contains("R.string.db_copy_failed")
				&& guard.contains("R.string.db_copy_mismatch"));
		String store = source(PACKAGE + "TripStore.java");
		assertTrue("the store's fallback is a string too",
			store.contains("R.string.db_not_open"));
		assertEquals("no fixed English message left in the guard", -1,
			guard.indexOf("Your old data is kept and nothing was changed."));
	}
}
