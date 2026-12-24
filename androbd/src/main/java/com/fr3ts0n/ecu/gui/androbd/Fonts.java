/*
 * Yaris Monitor - the bundled page fonts
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.graphics.Typeface;
import android.util.Log;

import androidx.core.content.res.ResourcesCompat;

/**
 * The two bundled fonts, Jost for page C and B612 for page D, with their OFL
 * licence files in res/raw. If a font cannot be loaded the system font is used
 * instead, and that is said in the log rather than crashing a screen.
 */
public final class Fonts
{
	private static final String TAG = "Fonts";

	private static Typeface jost;
	private static Typeface b612;
	private static Typeface b612Bold;
	private static boolean jostFailed;
	private static boolean b612Failed;

	private Fonts()
	{
		// static use only
	}

	/** @return the Jost font, or the system font when it is not available */
	public static Typeface jost(Context context)
	{
		if (jost == null && !jostFailed)
		{
			jost = load(context, R.font.jost, "Jost");
			jostFailed = jost == null;
		}
		return jost == null ? Typeface.DEFAULT : jost;
	}

	/** @return the B612 font, or the system font when it is not available */
	public static Typeface b612(Context context)
	{
		if (b612 == null && !b612Failed)
		{
			b612 = load(context, R.font.b612, "B612");
			b612Failed = b612 == null;
		}
		return b612 == null ? Typeface.DEFAULT : b612;
	}

	/** @return the bold B612 font, or the system bold when it is not available */
	public static Typeface b612Bold(Context context)
	{
		if (b612Bold == null && !b612Failed)
		{
			b612Bold = load(context, R.font.b612_bold, "B612 bold");
			b612Failed = b612Bold == null;
		}
		return b612Bold == null ? Typeface.DEFAULT_BOLD : b612Bold;
	}

	private static Typeface load(Context context, int resource, String name)
	{
		try
		{
			return ResourcesCompat.getFont(context, resource);
		}
		catch (Exception ex)
		{
			Log.w(TAG, "font " + name + " could not be loaded, using the system font", ex);
			return null;
		}
	}
}
