/*
 * Yaris Monitor - where a page's first and last row have to sit
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * His K8: the first rows were under the top bar and the last ones behind the
 * navigation bar.
 * <p>
 * The app targets a recent Android, which draws every window edge to edge: the
 * page starts at the very top of the screen, under the status bar and under the
 * action bar, and it ends under the navigation bar. The padding a page needs is
 * therefore the status bar plus the action bar at the top, and the navigation bar
 * at the bottom, added to whatever padding the page already had. This class is the
 * arithmetic of that, so it can be tested without a screen.
 */
final class PageInsets
{
	private PageInsets()
	{
	}

	/**
	 * His second fix after cee5254b: a hidden action bar keeps its last height, so the
	 * padding has to ask whether the bar is showing at all. The decision is here, where
	 * a test can check both cases.
	 *
	 * @param showing true when the action bar is on the screen
	 * @param height the height the bar reports, which it keeps when it is hidden
	 * @param themeHeight the height from the theme, used when the bar has none yet
	 * @return the height the page has to keep clear of, 0 when the bar is hidden
	 */
	static int actionBarHeight(boolean showing, int height, int themeHeight)
	{
		if (!showing)
		{
			// a hidden bar takes no room, whatever height it still reports
			return 0;
		}
		return height > 0 ? height : Math.max(0, themeHeight);
	}

	/**
	 * @param baseTop the padding the page had at the top
	 * @param statusBarTop the height of the status bar
	 * @param actionBarHeight the height of the action bar, 0 when the page has none
	 * @return the top padding which puts the first row below both bars
	 */
	static int top(int baseTop, int statusBarTop, int actionBarHeight)
	{
		return Math.max(0, baseTop) + Math.max(0, statusBarTop) + Math.max(0, actionBarHeight);
	}

	/**
	 * @param baseBottom the padding the page had at the bottom
	 * @param navigationBarBottom the height of the navigation bar
	 * @return the bottom padding which puts the last row above the navigation bar
	 */
	static int bottom(int baseBottom, int navigationBarBottom)
	{
		return Math.max(0, baseBottom) + Math.max(0, navigationBarBottom);
	}

	/**
	 * The side padding a page needs in landscape, where the navigation bar may be
	 * at the side.
	 *
	 * @param base the padding the page had on that side
	 * @param inset the inset of that side
	 * @return the padding for that side
	 */
	static int side(int base, int inset)
	{
		return Math.max(0, base) + Math.max(0, inset);
	}
}
