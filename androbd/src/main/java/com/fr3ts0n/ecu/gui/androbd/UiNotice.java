/*
 * Yaris Monitor - what the page says when the database is not usable
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.widget.Toast;

/**
 * One place which shows the migration or database message, once per page, so a
 * failed update never closes the app and is never silent.
 */
public final class UiNotice
{
	private UiNotice()
	{
		// static use only
	}

	/**
	 * @param activity the page
	 * @return true when a message was shown
	 */
	public static boolean show(Activity activity)
	{
		if (activity == null || activity.isFinishing())
		{
			return false;
		}
		String text = MigrationGuard.notice();
		if (text.length() == 0)
		{
			return false;
		}
		Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
		return true;
	}

	/**
	 * Runs a piece of work which needs the database, and shows the message instead
	 * of letting the page close when the database is not usable.
	 *
	 * @param activity the page
	 * @param work what to do
	 * @return true when the work ran
	 */
	public static boolean guard(Activity activity, Runnable work)
	{
		try
		{
			work.run();
			return true;
		}
		catch (TripStore.Unavailable failure)
		{
			show(activity);
			return false;
		}
	}
}
