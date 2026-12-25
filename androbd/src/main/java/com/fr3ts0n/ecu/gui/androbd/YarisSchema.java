/*
 * Yaris Monitor - database schema
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The whole schema in one place.
 * <p>
 * Phase 1 uses trips, readings, fuel fills and calibration. The tables for
 * phase 2 (faults, throttle events) are created now and stay empty, so adding
 * those screens later needs no data migration. Nothing is ever dropped.
 */
public final class YarisSchema
{
	/** schema version, raise together with a migration below */
	public static final int VERSION = 1;

	public static final String T_TRIP = "trip";
	public static final String T_READING = "reading";
	public static final String T_READING_MINUTE = "reading_minute";
	public static final String T_PID_ITEM = "pid_item";
	public static final String T_FUEL_FILL = "fuel_fill";
	public static final String T_FUEL_CALIBRATION = "fuel_calibration";
	public static final String T_FAULT = "fault";
	public static final String T_FAULT_READ = "fault_read";
	public static final String T_FAULT_WINDOW = "fault_window";
	public static final String T_THROTTLE_EVENT = "throttle_event";
	public static final String T_THROTTLE_PAIR = "throttle_pair";
	public static final String T_APP_EVENT = "app_event";
	public static final String T_META = "meta";

	/** how long raw readings are kept before they are rolled up */
	public static final long RAW_RETENTION_MS = 90L * 24L * 60L * 60L * 1000L;

	/**
	 * Roll the raw readings of one trip up into one row per minute, without ever
	 * making a minute worse: a minute which is already rolled up keeps its values
	 * unless the new group of readings has at least as many samples. The cleanup
	 * runs again on every start, and the raw readings around a mark are never
	 * deleted, so those rows come back every time; replacing a full minute with
	 * the thirty samples left around a mark would damage the data.
	 * <p>
	 * The first statement fills the minutes which are not there yet, the second
	 * only ever replaces a minute with one which has at least as many samples.
	 */
	/**
	 * The first statement fills the minutes which are not there yet, and the second
	 * only ever replaces a minute with one which has at least as many samples.
	 * <p>
	 * Both are written without "ON CONFLICT ... DO UPDATE", which SQLite only learned
	 * in 3.24: the app runs on Android 6 and up, where SQLite is older than that, so
	 * the update is a statement of its own with the same rule.
	 */
	public static final String ROLLUP_INSERT_SQL =
		"INSERT OR IGNORE INTO " + T_READING_MINUTE
			+ " (trip_id, minute_ms, pid, ofs, vmin, vavg, vmax, n)"
			+ " SELECT trip_id, (ts_ms / 60000) * 60000, pid, ofs,"
			+ " MIN(value), AVG(value), MAX(value), COUNT(*)"
			+ " FROM " + T_READING + " WHERE ts_ms < ?"
			+ " GROUP BY trip_id, (ts_ms / 60000) * 60000, pid, ofs";

	/**
	 * Replace a rolled up minute, but only by one with at least as many samples: the
	 * cleanup runs on every start, and the raw readings around a mark are never
	 * deleted, so a smaller group would damage a minute which was already complete.
	 */
	public static final String ROLLUP_UPDATE_SQL = rollupUpdateSql();

	/**
	 * @return the same group as the raw readings of the same trip, minute, PID and
	 *         offset, as a correlated condition on the minute table
	 */
	private static String sameGroup(String alias)
	{
		// a range on the reading's own time, never an expression around it: the index
		// (trip_id, pid, ts_ms) can only be used when the column stands alone. The
		// arithmetic form scanned the whole table once for every minute and every
		// column of the update, which took seconds on a long history.
		return " AND " + alias + ".trip_id = " + T_READING_MINUTE + ".trip_id"
			+ " AND " + alias + ".ts_ms >= " + T_READING_MINUTE + ".minute_ms"
			+ " AND " + alias + ".ts_ms < " + T_READING_MINUTE + ".minute_ms + 60000"
			+ " AND " + alias + ".pid = " + T_READING_MINUTE + ".pid"
			+ " AND " + alias + ".ofs = " + T_READING_MINUTE + ".ofs";
	}

	private static String rollupUpdateSql()
	{
		String from = " FROM " + T_READING + " r WHERE r.ts_ms < ?";
		String group = sameGroup("r");
		return "UPDATE " + T_READING_MINUTE + " SET"
			+ " vmin = (SELECT MIN(r.value)" + from + group + "),"
			+ " vavg = (SELECT AVG(r.value)" + from + group + "),"
			+ " vmax = (SELECT MAX(r.value)" + from + group + "),"
			+ " n = (SELECT COUNT(*)" + from + group + ")"
			+ " WHERE (SELECT COUNT(*)" + from + group + ") >= n"
			+ " AND (SELECT COUNT(*)" + from + group + ") > 0";
	}

	/** the same three statements, for one trip at a time */
	public static final String ROLLUP_INSERT_TRIP_SQL =
		"INSERT OR IGNORE INTO " + T_READING_MINUTE
			+ " (trip_id, minute_ms, pid, ofs, vmin, vavg, vmax, n)"
			+ " SELECT trip_id, (ts_ms / 60000) * 60000, pid, ofs,"
			+ " MIN(value), AVG(value), MAX(value), COUNT(*)"
			+ " FROM " + T_READING + " WHERE ts_ms < ? AND trip_id = ?"
			+ " GROUP BY trip_id, (ts_ms / 60000) * 60000, pid, ofs";

	/** the update of the same trip: the same rule, one trip at a time */
	public static final String ROLLUP_UPDATE_TRIP_SQL = rollupUpdateTripSql();

	/** the drop of the raw readings of one trip, the same mark windows kept */
	public static final String PRUNE_TRIP_SQL =
		"DELETE FROM " + T_READING
			+ " WHERE trip_id = ? AND ts_ms < ? AND NOT EXISTS (SELECT 1 FROM " + T_APP_EVENT
			+ " WHERE kind IN (?, ?, ?) AND ABS(" + T_APP_EVENT + ".ts_ms - "
			+ T_READING + ".ts_ms) <= ?)";

	/** the oldest trip which still has raw readings past the cutoff, if any */
	/**
	 * The oldest trip which still has readings the cleanup would drop.
	 * <p>
	 * The window is compared with CAST(? AS INTEGER): this statement is run with
	 * rawQuery, which binds every value as TEXT, and an expression such as ABS()
	 * has no column affinity to coerce it back. Without the cast a number is
	 * compared with text, which SQLite always finds true, so every reading looked
	 * kept and no trip was ever cleaned on a phone.
	 */
	public static final String OLDEST_TRIP_TO_CLEAN_SQL =
		"SELECT trip_id FROM " + T_READING + " WHERE ts_ms < ?"
			+ " AND NOT EXISTS (SELECT 1 FROM " + T_APP_EVENT
			+ " WHERE kind IN (?, ?, ?) AND ABS(" + T_APP_EVENT + ".ts_ms - "
			+ T_READING + ".ts_ms) <= CAST(? AS INTEGER))"
			+ " ORDER BY trip_id LIMIT 1";

	private static String rollupUpdateTripSql()
	{
		String from = " FROM " + T_READING + " r WHERE r.ts_ms < ?";
		String group = sameGroup("r");
		return "UPDATE " + T_READING_MINUTE + " SET"
			+ " vmin = (SELECT MIN(r.value)" + from + group + "),"
			+ " vavg = (SELECT AVG(r.value)" + from + group + "),"
			+ " vmax = (SELECT MAX(r.value)" + from + group + "),"
			+ " n = (SELECT COUNT(*)" + from + group + ")"
			+ " WHERE " + T_READING_MINUTE + ".trip_id = ?"
			+ " AND (SELECT COUNT(*)" + from + group + ") >= n"
			+ " AND (SELECT COUNT(*)" + from + group + ") > 0";

	}

	/** the raw readings older than the cutoff, which are rolled up and dropped */
	public static final String PRUNE_SQL =
		"DELETE FROM " + T_READING
			+ " WHERE ts_ms < ? AND NOT EXISTS (SELECT 1 FROM " + T_APP_EVENT
			+ " WHERE kind IN (?, ?, ?) AND ABS(" + T_APP_EVENT + ".ts_ms - "
			+ T_READING + ".ts_ms) <= ?)";

	private YarisSchema()
	{
		// static use only
	}

	/**
	 * @return statements which create a fresh database
	 */
	public static String[] createStatements()
	{
		return new String[]{
			"CREATE TABLE " + T_TRIP + " ("
				+ "id INTEGER PRIMARY KEY AUTOINCREMENT,"
				+ "started_ms INTEGER NOT NULL,"
				+ "ended_ms INTEGER,"
				+ "duration_ms INTEGER,"
				+ "distance_km REAL,"
				+ "fuel_l_est REAL,"
				+ "fuel_l_corr REAL,"
				+ "avg_speed_kmh REAL,"
				+ "max_speed_kmh REAL,"
				+ "max_rpm REAL,"
				+ "max_coolant_c REAL,"
				+ "avg_l_100km REAL,"
				+ "n_total INTEGER NOT NULL DEFAULT 0,"
				+ "n_fast INTEGER NOT NULL DEFAULT 0,"
				+ "n_med INTEGER NOT NULL DEFAULT 0,"
				+ "n_slow INTEGER NOT NULL DEFAULT 0,"
				+ "requests_per_s REAL,"
				+ "disconnect_ms INTEGER NOT NULL DEFAULT 0,"
				+ "protocol TEXT,"
				+ "adapter TEXT,"
				+ "close_reason TEXT,"
				+ "is_demo INTEGER NOT NULL DEFAULT 0,"
				+ "closed INTEGER NOT NULL DEFAULT 0)",

			"CREATE TABLE " + T_READING + " ("
				+ "id INTEGER PRIMARY KEY AUTOINCREMENT,"
				+ "trip_id INTEGER NOT NULL,"
				+ "ts_ms INTEGER NOT NULL,"
				+ "pid INTEGER NOT NULL,"
				+ "ofs INTEGER NOT NULL DEFAULT 0,"
				+ "value REAL NOT NULL)",
			"CREATE INDEX idx_reading_trip_pid_ts ON " + T_READING + " (trip_id, pid, ts_ms)",
			"CREATE INDEX idx_reading_ts ON " + T_READING + " (ts_ms)",

			"CREATE TABLE " + T_READING_MINUTE + " ("
				+ "trip_id INTEGER NOT NULL,"
				+ "minute_ms INTEGER NOT NULL,"
				+ "pid INTEGER NOT NULL,"
				+ "ofs INTEGER NOT NULL DEFAULT 0,"
				+ "vmin REAL,"
				+ "vavg REAL,"
				+ "vmax REAL,"
				+ "n INTEGER,"
				+ "PRIMARY KEY (trip_id, minute_ms, pid, ofs))",

			"CREATE TABLE " + T_PID_ITEM + " ("
				+ "pid INTEGER NOT NULL,"
				+ "ofs INTEGER NOT NULL DEFAULT 0,"
				+ "mnemonic TEXT,"
				+ "units TEXT,"
				+ "PRIMARY KEY (pid, ofs))",

			"CREATE TABLE " + T_FUEL_FILL + " ("
				+ "id INTEGER PRIMARY KEY AUTOINCREMENT,"
				+ "ts_ms INTEGER NOT NULL,"
				+ "litres REAL NOT NULL,"
				+ "full_tank INTEGER NOT NULL DEFAULT 1,"
				+ "price_total REAL,"
				+ "odometer_km REAL,"
				+ "note TEXT)",

			"CREATE TABLE " + T_FUEL_CALIBRATION + " ("
				+ "id INTEGER PRIMARY KEY AUTOINCREMENT,"
				+ "from_fill_id INTEGER,"
				+ "to_fill_id INTEGER,"
				+ "actual_l REAL,"
				+ "est_l REAL,"
				+ "factor REAL,"
				+ "created_ms INTEGER,"
				+ "applied_ms INTEGER)",

			"CREATE TABLE " + T_FAULT + " ("
				+ "id INTEGER PRIMARY KEY AUTOINCREMENT,"
				+ "code TEXT NOT NULL,"
				+ "code_type TEXT NOT NULL DEFAULT 'stored',"
				+ "description TEXT,"
				+ "first_seen_ms INTEGER,"
				+ "last_seen_ms INTEGER,"
				+ "trips_seen INTEGER NOT NULL DEFAULT 1,"
				+ "status TEXT NOT NULL DEFAULT 'active',"
				+ "status_ms INTEGER,"
				+ "origin TEXT NOT NULL DEFAULT 'read',"
				+ "UNIQUE (code, code_type))",

			"CREATE TABLE " + T_FAULT_READ + " ("
				+ "id INTEGER PRIMARY KEY AUTOINCREMENT,"
				+ "trip_id INTEGER,"
				+ "ts_ms INTEGER NOT NULL,"
				+ "service INTEGER NOT NULL,"
				+ "result TEXT NOT NULL,"
				+ "num_codes INTEGER,"
				+ "detail TEXT)",
			"CREATE INDEX idx_fault_read_ts ON " + T_FAULT_READ + " (ts_ms)",

			"CREATE TABLE " + T_FAULT_WINDOW + " ("
				+ "fault_id INTEGER NOT NULL,"
				+ "ts_ms INTEGER NOT NULL,"
				+ "pid INTEGER NOT NULL,"
				+ "ofs INTEGER NOT NULL DEFAULT 0,"
				+ "value REAL NOT NULL)",
			"CREATE INDEX idx_fault_window ON " + T_FAULT_WINDOW + " (fault_id, ts_ms)",

			"CREATE TABLE " + T_THROTTLE_EVENT + " ("
				+ "id INTEGER PRIMARY KEY AUTOINCREMENT,"
				+ "trip_id INTEGER,"
				+ "start_ms INTEGER,"
				+ "end_ms INTEGER,"
				+ "min_v REAL,"
				+ "max_v REAL,"
				+ "pairs INTEGER,"
				+ "tp_avg REAL,"
				+ "tpb_avg REAL,"
				+ "low_limit REAL,"
				+ "high_limit REAL)",

			"CREATE TABLE " + T_THROTTLE_PAIR + " ("
				+ "event_id INTEGER NOT NULL,"
				+ "ts_ms INTEGER NOT NULL,"
				+ "tp REAL,"
				+ "tpb REAL,"
				+ "volts REAL,"
				+ "flagged INTEGER NOT NULL DEFAULT 0)",

			"CREATE TABLE " + T_APP_EVENT + " ("
				+ "id INTEGER PRIMARY KEY AUTOINCREMENT,"
				+ "ts_ms INTEGER NOT NULL,"
				+ "kind TEXT NOT NULL,"
				+ "detail TEXT)",

			"CREATE TABLE " + T_META + " ("
				+ "k TEXT PRIMARY KEY,"
				+ "v TEXT)"
		};
	}

	/**
	 * @param fromVersion version the database is currently at
	 * @return statements which bring it to VERSION
	 */
	public static String[] upgradeStatements(int fromVersion)
	{
		StringBuilder statements = new StringBuilder();
		int version = fromVersion;
		// migrations are added here as (version, statements) pairs, never edited
		if (version < 1)
		{
			version = 1;
		}
		// no migration yet, VERSION 1 is the first schema
		if (statements.length() == 0)
		{
			return new String[0];
		}
		return statements.toString().split("\n");
	}

	/** table names in schema order, used by the migration test */
	public static String[] tables()
	{
		return new String[]{T_TRIP, T_READING, T_READING_MINUTE, T_PID_ITEM, T_FUEL_FILL,
			T_FUEL_CALIBRATION, T_FAULT, T_FAULT_READ, T_FAULT_WINDOW, T_THROTTLE_EVENT,
			T_THROTTLE_PAIR, T_APP_EVENT, T_META};
	}
}
