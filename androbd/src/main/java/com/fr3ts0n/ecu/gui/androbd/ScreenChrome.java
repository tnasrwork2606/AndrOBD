/*
 * Yaris Monitor - the system bars of the new screens
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Build;
import android.view.View;
import android.view.Window;

/**
 * The status bar of the trip and fuel screens: the clock and the icons have to
 * be dark on a light background and light on a dark one, in both themes.
 */
public final class ScreenChrome
{
	private ScreenChrome()
	{
		// static use only
	}

	/**
	 * @param activity the screen to adjust
	 */
	public static void applyStatusBar(Activity activity)
	{
		if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M)
		{
			return;
		}
		Window window = activity.getWindow();
		if (window == null)
		{
			return;
		}
		boolean lightBackground = !isNight(activity);
		View decor = window.getDecorView();
		int flags = decor.getSystemUiVisibility();
		if (lightBackground)
		{
			flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
		}
		else
		{
			flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
		}
		decor.setSystemUiVisibility(flags);
	}

	/**
	 * @param activity the screen to ask
	 * @return true when the dark theme is showing
	 */
	public static boolean isNight(Activity activity)
	{
		int mode = activity.getResources().getConfiguration().uiMode
			& Configuration.UI_MODE_NIGHT_MASK;
		return mode == Configuration.UI_MODE_NIGHT_YES;
	}
}
