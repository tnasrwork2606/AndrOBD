/*
 * Yaris Monitor - database helper
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

/**
 * Opens the on device database. Real trips and Demo trips live in two separate
 * files, so demo data can never be mixed into the user's own history.
 */
public class YarisDb extends SQLiteOpenHelper
{
	private static final String TAG = "YarisDb";

	/** database file for real trips */
	public static final String DB_REAL = "yaris_monitor.db";
	/** database file for Demo mode trips */
	public static final String DB_DEMO = "yaris_monitor_demo.db";

	public YarisDb(Context context, String name)
	{
		super(context, name, null, YarisSchema.VERSION);
		setWriteAheadLoggingEnabled(true);
	}

	@Override
	public void onCreate(SQLiteDatabase db)
	{
		for (String statement : YarisSchema.createStatements())
		{
			db.execSQL(statement);
		}
		Log.i(TAG, "created schema version " + YarisSchema.VERSION);
	}

	@Override
	public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion)
	{
		String[] statements = YarisSchema.upgradeStatements(oldVersion);
		for (String statement : statements)
		{
			if (statement != null && statement.trim().length() > 0)
			{
				db.execSQL(statement);
			}
		}
		Log.i(TAG, "upgraded schema " + oldVersion + " -> " + newVersion);
	}

	@Override
	public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion)
	{
		// the app never writes a schema older than the one it knows
		Log.w(TAG, "downgrade from " + oldVersion + " to " + newVersion + " ignored");
	}
}
