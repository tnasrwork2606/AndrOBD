/*
 * Yaris Monitor - the padding a page needs under the bars
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;

/**
 * His K8: the page starts at the top of the screen, under the status bar and the
 * action bar, and ends under the navigation bar. The padding is the bars plus what
 * the page already had, on every screen size he named.
 */
public class PageInsetsTest
{
	@Test
	public void hisSamsungScreen()
	{
		/* 1080 x 2316: the status bar is about 100 px, the action bar about 175 px
		   and the navigation bar about 130 px. A row of about 150 px hidden under
		   the two top bars is the case he described. */
		assertEquals("below the status bar and the action bar", 275, PageInsets.top(0, 100, 175));
		assertEquals("above the navigation bar", 130, PageInsets.bottom(0, 130));
	}

	@Test
	public void thePagesOwnPaddingIsKept()
	{
		// the list has 4 dp of its own top and bottom padding: it is added, not lost
		assertEquals(279, PageInsets.top(4, 100, 175));
		assertEquals(134, PageInsets.bottom(4, 130));
	}

	@Test
	public void aPageWithoutBarsGetsNothing()
	{
		assertEquals("no status bar, no action bar", 0, PageInsets.top(0, 0, 0));
		assertEquals("no navigation bar", 0, PageInsets.bottom(0, 0));
	}

	/**
	 * His review of 1383992a: when the action bar hides, the empty band it leaves has
	 * to go, and it has to come back when the bar shows. The padding is computed again
	 * for both, with the bar's height read fresh, so the page's own padding and the
	 * status bar stay.
	 */
	@Test
	public void theEmptyBandGoesWhenTheActionBarHidesAndComesBackWhenItShows()
	{
		int withTheBar = PageInsets.top(4, 100, 175);
		int withoutTheBar = PageInsets.top(4, 100, 0);
		assertEquals("the band is the action bar's height", 175, withTheBar - withoutTheBar);
		assertEquals("the status bar and the page's own padding stay", 104, withoutTheBar);
		assertEquals("and the band is back with the bar", withTheBar, PageInsets.top(4, 100, 175));
	}

	/**
	 * His second fix after cee5254b: a hidden bar keeps its last height, so the padding
	 * has to ask whether the bar is showing at all, and a hidden bar must count as 0.
	 */
	@Test
	public void aHiddenBarTakesNoRoomWhateverHeightItReports()
	{
		assertEquals("the bar is showing: its height counts", 175,
			PageInsets.actionBarHeight(true, 175, 160));
		assertEquals("the bar has no height yet: the theme's is used", 160,
			PageInsets.actionBarHeight(true, 0, 160));
		assertEquals("the bar is hidden: no band, whatever it still reports", 0,
			PageInsets.actionBarHeight(false, 175, 160));
		assertEquals("hidden and no theme value either", 0,
			PageInsets.actionBarHeight(false, 0, 0));
	}

	/**
	 * And the app asks for that computation: hiding or showing the action bar starts an
	 * inset pass, which it did not before, so the band stayed.
	 */
	@Test
	public void theAppAsksForTheInsetsWhenTheActionBarHides()
	{
		File file = new File("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java");
		if (!file.isFile())
		{
			file = new File("../androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/MainActivity.java");
		}
		String text;
		try
		{
			text = new String(java.nio.file.Files.readAllBytes(file.toPath()),
				java.nio.charset.Charset.forName("UTF-8"));
		}
		catch (java.io.IOException failure)
		{
			throw new IllegalStateException("cannot read " + file.getAbsolutePath(), failure);
		}
		int hide = text.indexOf("ab.hide();");
		int ask = text.indexOf("requestPageInsets();", hide);
		assertTrue("the inset pass is asked for after the bar hides", hide > 0 && ask > hide);
		assertTrue("and the page's padding is computed again there",
			text.contains("ViewCompat.requestApplyInsets(insetPage)"));
	}

	@Test
	public void theSidesInLandscape()
	{
		// landscape with the navigation bar at the side
		assertEquals(4 + 130, PageInsets.side(4, 130));
		assertEquals("no inset, the page keeps its padding", 4, PageInsets.side(4, 0));
	}

	@Test
	public void nonsenseValuesAreTreatedAsNoBar()
	{
		assertEquals(0, PageInsets.top(0, -5, -5));
		assertEquals(0, PageInsets.bottom(0, -5));
		assertEquals(0, PageInsets.side(0, -5));
	}
}
