/*
 * Yaris Monitor - the copy taken before a schema change
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The copy which is taken before the database is opened for a schema change.
 * <p>
 * The copy cannot be taken inside {@code onUpgrade}: the helper is already inside
 * its own transaction there, so the write ahead log cannot be folded into the
 * file and the copy misses the newest rows. So the check happens first, on the
 * file alone: if its version is older than the one the app knows, the log is
 * checkpointed, the file is copied, and the copy is opened and counted before
 * anything is migrated. If the copy is not good, nothing is migrated.
 */
public final class MigrationGuard
{
	private static final String TAG = "MigrationGuard";

	/** one page at a time, because several pages open their own store */
	private static final Object LOCK = new Object();

	/** the copy for this file is good and the migration may run */
	private static final Map<String, Boolean> COPY_OK = new LinkedHashMap<String, Boolean>();
	/** what to say on screen about the last attempt */
	private static volatile String notice = "";

	private MigrationGuard()
	{
		// static use only
	}

	/** @return what the page should say, or the empty string */
	public static String notice()
	{
		return notice == null ? "" : notice;
	}

	/** @param text what the page should say */
	public static void setNotice(String text)
	{
		notice = text == null ? "" : text;
	}

	/**
	 * @param name the database file
	 * @return true when the migration may run: the file is new, already current,
	 *         or copied and counted
	 */
	public static boolean mayMigrate(String name)
	{
		synchronized (LOCK)
		{
			Boolean ok = COPY_OK.get(name);
			return ok != null && ok.booleanValue();
		}
	}

	/**
	 * Copy the database before the helper opens it, when its version is older than
	 * the one the app knows.
	 *
	 * @param context the app context
	 * @param name the database file
	 * @return true when the migration may run
	 */
	public static boolean prepare(Context context, String name)
	{
		synchronized (LOCK)
		{
			if (COPY_OK.containsKey(name))
			{
				return COPY_OK.get(name).booleanValue();
			}
			boolean ok = prepareLocked(context, name);
			COPY_OK.put(name, Boolean.valueOf(ok));
			return ok;
		}
	}

	private static boolean prepareLocked(Context context, String name)
	{
		if (context == null || name == null)
		{
			return false;
		}
		File file = context.getDatabasePath(name);
		if (file == null || !file.isFile())
		{
			// a new database: nothing to copy, the schema is created from scratch
			notice = "";
			return true;
		}
		int version = versionOf(file);
		if (version >= YarisSchema.VERSION)
		{
			notice = "";
			return true;
		}
		// fold the write ahead log into the file, on a connection of its own
		if (!checkpoint(file))
		{
			notice = "The database could not be prepared for the update. "
				+ "Your old data is kept and nothing was changed.";
			Log.w(TAG, "checkpoint refused, no migration");
			return false;
		}
		if (!YarisStorage.copyDatabase(context, name))
		{
			notice = "The copy of the database could not be made. "
				+ "Your old data is kept and nothing was changed.";
			Log.w(TAG, "copy failed, no migration");
			return false;
		}
		File copy = new File(file.getParentFile(), name + YarisStorage.BACKUP_SUFFIX);
		Map<String, Integer> before = counts(file);
		Map<String, Integer> after = counts(copy);
		if (!sameCounts(before, after))
		{
			notice = "The copy of the database does not match. "
				+ "Your old data is kept and nothing was changed.";
			Log.w(TAG, "copy does not match: " + before + " vs " + after);
			return false;
		}
		notice = "";
		return true;
	}

	/**
	 * @param before the counts of the file
	 * @param after the counts of the copy
	 * @return true when both are known and every table has the same number of rows
	 */
	static boolean sameCounts(Map<String, Integer> before, Map<String, Integer> after)
	{
		return before != null && after != null && before.equals(after);
	}

	/** @return the user_version of that file, or -1 when it cannot be read */
	static int versionOf(File file)
	{
		SQLiteDatabase database = null;
		Cursor cursor = null;
		try
		{
			// opened with write ahead logging, so that Android does not move the
			// journal mode and fold the log in behind our back
			database = SQLiteDatabase.openDatabase(file.getPath(), null,
				SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING);
			cursor = database.rawQuery("PRAGMA user_version", null);
			return cursor.moveToNext() ? cursor.getInt(0) : -1;
		}
		catch (RuntimeException failure)
		{
			Log.w(TAG, "the version could not be read: " + failure.getMessage());
			return -1;
		}
		finally
		{
			close(cursor, database);
		}
	}

	/** @return true when the write ahead log was folded into the file */
	static boolean checkpoint(File file)
	{
		SQLiteDatabase database = null;
		Cursor cursor = null;
		int[] answer = null;
		try
		{
			// the same connection mode as the version read: with write ahead logging
			// the journal mode does not change and the log really is folded in
			database = SQLiteDatabase.openDatabase(file.getPath(), null,
				SQLiteDatabase.OPEN_READWRITE | SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING);
			cursor = database.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null);
			if (cursor.moveToNext())
			{
				answer = new int[cursor.getColumnCount()];
				for (int i = 0; i < answer.length; i++)
				{
					answer[i] = cursor.getInt(i);
				}
			}
		}
		catch (RuntimeException failure)
		{
			Log.w(TAG, "the checkpoint failed: " + failure.getMessage());
			return false;
		}
		finally
		{
			close(cursor, database);
		}
		if (!checkpointFolded(answer))
		{
			return false;
		}
		// and the log must be gone from the file's side too: a copy taken while the
		// -wal file still holds rows would miss them
		return !logStillHoldsRows(file);
	}

	/**
	 * The answer of PRAGMA wal_checkpoint(TRUNCATE): busy, frames in the log,
	 * frames written to the file.
	 * <p>
	 * On a real phone the answer is 0, -1, -1: opening the file without write
	 * ahead logging makes Android move the journal mode away from WAL, which
	 * already folds the log into the file, and SQLite then says there is no log to
	 * checkpoint. That is not a failure. Refusing it would refuse every migration
	 * on a phone and stop the recording for good, which is worse than the schema
	 * change it was meant to protect.
	 *
	 * @param answer the numbers of the pragma, null when it said nothing
	 * @return true when nothing is left in the log
	 */
	static boolean checkpointFolded(int[] answer)
	{
		// busy, log frames, checkpointed frames
		if (answer == null || answer.length < 3 || answer[0] != 0)
		{
			// no answer, or the file was busy: nothing can be said about the log
			return false;
		}
		// 0: the log was folded into the file. -1: the file is not in write ahead
		// logging at all, so its log is already in the file and there is nothing to
		// fold in. A positive number is a log which still holds rows.
		return answer[1] <= 0;
	}

	/**
	 * @param file the database file
	 * @return true when a -wal file is still there with rows in it
	 */
	static boolean logStillHoldsRows(File file)
	{
		File log = new File(file.getPath() + "-wal");
		return log.isFile() && log.length() > 0L;
	}

	/** @return the row count of every table in that file, or null */
	static Map<String, Integer> counts(File file)
	{
		SQLiteDatabase database = null;
		Cursor cursor = null;
		Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
		try
		{
			database = SQLiteDatabase.openDatabase(file.getPath(), null,
				SQLiteDatabase.OPEN_READONLY);
			cursor = database.rawQuery("SELECT name FROM sqlite_master"
				+ " WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name", null);
			java.util.List<String> tables = new java.util.ArrayList<String>();
			while (cursor.moveToNext())
			{
				tables.add(cursor.getString(0));
			}
			close(cursor, null);
			cursor = null;
			for (String table : tables)
			{
				Cursor count = database.rawQuery("SELECT COUNT(*) FROM \"" + table + "\"", null);
				try
				{
					counts.put(table, count.moveToNext() ? Integer.valueOf(count.getInt(0))
						: Integer.valueOf(0));
				}
				finally
				{
					count.close();
				}
			}
			return counts;
		}
		catch (RuntimeException failure)
		{
			Log.w(TAG, "the counts could not be read: " + failure.getMessage());
			return null;
		}
		finally
		{
			close(cursor, database);
		}
	}

	private static void close(Cursor cursor, SQLiteDatabase database)
	{
		if (cursor != null)
		{
			try
			{
				cursor.close();
			}
			catch (RuntimeException ignored)
			{
				// closing twice is not an error
			}
		}
		if (database != null)
		{
			try
			{
				database.close();
			}
			catch (RuntimeException ignored)
			{
				// closing twice is not an error
			}
		}
	}
}
