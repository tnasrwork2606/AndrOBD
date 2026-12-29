/*
 * Yaris Monitor - the padding a page needs under the bars
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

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
