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
	public static final String DB_REAL = YarisStorage.DB_REAL;
	/** database file for Demo mode trips */
	public static final String DB_DEMO = YarisStorage.DB_DEMO;

	/** the database file this helper opens, kept for the copy before a migration */
	private final String name;
	/** kept for the copy and for the note the page shows after a migration */
	private final Context context;

	public YarisDb(Context context, String name)
	{
		super(context, name, null, YarisSchema.VERSION);
		this.name = name;
		this.context = context.getApplicationContext();
		setWriteAheadLoggingEnabled(true);
	}

	/** where the last migration ended up, so the page can say it on screen */
	public static final String PREFS = "yaris_db";
	public static final String KEY_MIGRATION = "migration_result";

	@Override
	public void onCreate(SQLiteDatabase db)
	{
		for (String statement : YarisSchema.createStatements())
		{
			db.execSQL(statement);
		}
		for (String seed : YarisSchema.seedCarStatements())
		{
			db.execSQL(seed);
		}
		Log.i(TAG, "created schema version " + YarisSchema.VERSION);
	}

	@Override
	public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion)
	{
		// the write ahead log holds the newest rows: fold it into the file first, or
		// the copy misses them
		try
		{
			db.execSQL("PRAGMA wal_checkpoint(TRUNCATE)");
		}
		catch (RuntimeException noWal)
		{
			Log.w(TAG, "no checkpoint before the copy: " + noWal.getMessage());
		}
		// a copy of the database first: if the migration fails he keeps the old file
		boolean copied = YarisStorage.copyDatabase(context, name);
		String[] statements = YarisSchema.upgradeStatements(oldVersion);
		try
		{
			// one transaction: a failure anywhere leaves the old schema and the old rows
			db.beginTransaction();
			try
			{
				for (String statement : statements)
				{
					if (statement != null && statement.trim().length() > 0)
					{
						db.execSQL(statement);
					}
				}
				db.setTransactionSuccessful();
			}
			finally
			{
				db.endTransaction();
			}
			context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
				.putString(KEY_MIGRATION, "ok " + oldVersion + " to " + newVersion
					+ (copied ? " (copy kept)" : " (no copy)")).apply();
			Log.i(TAG, "upgraded schema " + oldVersion + " -> " + newVersion);
		}
		catch (RuntimeException failure)
		{
			// the old rows are still there, and the page says so
			context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
				.putString(KEY_MIGRATION, "failed " + oldVersion + " to " + newVersion
					+ ": " + failure.getMessage() + " - the old data is kept")
				.apply();
			Log.e(TAG, "migration failed, old data kept", failure);
			throw failure;
		}
	}

	@Override
	public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion)
	{
		// the app never writes a schema older than the one it knows
		Log.w(TAG, "downgrade from " + oldVersion + " to " + newVersion + " ignored");
	}
}
