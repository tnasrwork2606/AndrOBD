/*
 * Yaris Monitor - where the data lives
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Database names and the rule for switching between them.
 * <p>
 * Real trips and Demo trips are two separate files, so a demo reading can never
 * end up in the user's own history, and the other way round. The recorder is
 * replaced whenever the mode changes, never reused.
 */
public final class YarisStorage
{
	/** database file for real trips */
	public static final String DB_REAL = "yaris_monitor.db";
	/** database file for Demo mode trips */
	public static final String DB_DEMO = "yaris_monitor_demo.db";

	private YarisStorage()
	{
		// static use only
	}

	/**
	 * @param demo true for the demo database
	 * @return the database file name for that mode
	 */
	public static String databaseName(boolean demo)
	{
		return demo ? DB_DEMO : DB_REAL;
	}

	/**
	 * @param currentIsDemo whether the recorder in use writes demo data
	 * @param requestedDemo whether the new recorder must write demo data
	 * @return true when the recorder has to be closed and replaced
	 */
	public static boolean shouldReplaceRecorder(boolean currentIsDemo, boolean requestedDemo)
	{
		return currentIsDemo != requestedDemo;
	}
}
