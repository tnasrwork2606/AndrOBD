/*
 * Yaris Monitor - trip storage
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;

import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads and writes trips, readings and fuel fills.
 * <p>
 * Readings are collected in memory and written in batches, at least every five
 * seconds while a trip runs, so a stopped app or a power cut loses at most the
 * last few seconds. A trip which was never closed is closed at the next start
 * from its last saved reading.
 */
public class TripStore
{
	private static final String TAG = "TripStore";

	/** PIDs the trip aggregates are built from */
	public static final int PID_COOLANT = 0x05;
	public static final int PID_RPM = 0x0C;
	public static final int PID_SPEED = 0x0D;
	public static final int PID_MAF = 0x10;
	public static final int PID_TP = 0x11;
	/** relative throttle position, polled slowly */
	public static final int PID_RELATIVE_TP = 0x45;

	/** one buffered reading */
	private static final class Reading
	{
		long ts;
		int pid;
		int ofs;
		double value;
	}

	/** one row of the trips screen */
	public static class TripRow
	{
		public long id;
		public long startedMs;
		public long endedMs;
		public long durationMs;
		public double distanceKm;
		public double fuelLitres;
		public double avgSpeedKmh;
		public double maxSpeedKmh;
		public double maxRpm;
		public double maxCoolantC;
		public double avgLitresPer100Km;
		public double requestsPerSecond;
		public String protocol;
		public String closeReason;
		public boolean demo;
		/** true for the trip that is being recorded right now */
		public boolean recording;
	}

	/** what the app suggests after two full tanks */
	public static class Suggestion
	{
		public boolean available;
		public double actualLitres;
		public double estimatedLitres;
		public double distanceKm;
		public int tripCount;
		public double factor = Double.NaN;
		public double odometerDeltaKm = Double.NaN;
		public boolean tripsMayBeMissing;
	}

	private final YarisDb helper;
	private final boolean demo;
	private SQLiteDatabase db;
	private final List<Reading> buffer = new ArrayList<Reading>();

	private long tripId = -1L;
	private long startedMs;
	private double distanceKm;
	private double fuelLitres;
	private double maxSpeedKmh;
	private double maxRpm;
	private double maxCoolantC;
	private long nTotal;
	private long nFast;
	private long nMed;
	private long nSlow;
	private long lastSpeedTs = -1L;
	private double lastSpeedKmh;
	private long lastMafTs = -1L;
	private double lastLitresPerHour;
	private double lastTp = Double.NaN;
	private double lastRpmValue;
	private long disconnectedSinceMs = -1L;
	private long disconnectTotalMs;
	private String protocolName;
	private String adapterName;
	private double measuredRate;
	private final FuelCutDetector fuelCut = new FuelCutDetector();

	public TripStore(Context context, boolean demoMode)
	{
		demo = demoMode;
		helper = new YarisDb(context.getApplicationContext(),
			YarisStorage.databaseName(demoMode));
	}

	public boolean isDemo()
	{
		return demo;
	}

	private synchronized SQLiteDatabase db()
	{
		if (db == null || !db.isOpen())
		{
			db = helper.getWritableDatabase();
		}
		return db;
	}

	/**
	 * open the database, close trips left open by a crash and roll up old data
	 */
	public synchronized void open()
	{
		db();
		closeInterruptedTrips();
		rollUpAndPrune();
		restoreClosedThrottle();
	}

	public synchronized void close()
	{
		flush();
		helper.close();
		db = null;
	}

	/* ------------------------------------------------------------------ */
	/* trip recording                                                     */
	/* ------------------------------------------------------------------ */

	/**
	 * start a new trip and write its row immediately, so a crash leaves a
	 * trip which can be closed at the next start
	 */
	public synchronized long startTrip(long timestampMs, String protocol, String adapter)
	{
		flush();
		tripId = -1L;
		startedMs = timestampMs;
		distanceKm = 0.0;
		fuelLitres = 0.0;
		maxSpeedKmh = 0.0;
		maxRpm = 0.0;
		maxCoolantC = 0.0;
		nTotal = 0;
		nFast = 0;
		nMed = 0;
		nSlow = 0;
		lastSpeedTs = -1L;
		lastSpeedKmh = 0.0;
		lastMafTs = -1L;
		lastLitresPerHour = 0.0;
		lastTp = Double.NaN;
		lastRpmValue = 0.0;
		disconnectedSinceMs = -1L;
		disconnectTotalMs = 0L;
		measuredRate = 0.0;
		// the closed throttle position belongs to the car, not to the trip
		fuelCut.resetForTrip();
		protocolName = protocol;
		adapterName = adapter;

		ContentValues values = new ContentValues();
		values.put("started_ms", Long.valueOf(timestampMs));
		values.put("protocol", protocol);
		values.put("adapter", adapter);
		values.put("is_demo", Integer.valueOf(demo ? 1 : 0));
		values.put("closed", Integer.valueOf(0));
		tripId = db().insert(YarisSchema.T_TRIP, null, values);
		Log.i(TAG, "trip started: " + tripId);
		return tripId;
	}

	public synchronized long getTripId()
	{
		return tripId;
	}

	public synchronized boolean isRecording()
	{
		return tripId > 0;
	}

	/**
	 * add one reading; the arrival time is the time the answer came in
	 */
	public synchronized void addReading(long timestampMs, int pid, int ofs, double value)
	{
		if (tripId <= 0)
		{
			return;
		}
		Reading reading = new Reading();
		reading.ts = timestampMs;
		reading.pid = pid;
		reading.ofs = ofs;
		reading.value = value;
		buffer.add(reading);
		nTotal++;

		switch (PollPlanner.groupOf(pid))
		{
			case PollPlanner.GROUP_FAST:
				nFast++;
				break;
			case PollPlanner.GROUP_MEDIUM:
				nMed++;
				break;
			case PollPlanner.GROUP_SLOW:
				nSlow++;
				break;
			default:
				break;
		}

		switch (pid)
		{
			case PID_SPEED:
				if (lastSpeedTs > 0 && timestampMs > lastSpeedTs && timestampMs - lastSpeedTs < 10000L)
				{
					distanceKm += FuelCalc.integratePerHour(lastSpeedKmh, value,
						timestampMs - lastSpeedTs);
				}
				lastSpeedTs = timestampMs;
				lastSpeedKmh = value;
				fuelCut.onThrottle(lastTp, value, lastRpmValue);
				if (value > maxSpeedKmh)
				{
					maxSpeedKmh = value;
				}
				break;

			case PID_MAF:
			{
				double litresPerHour = FuelCalc.litresPerHour(value);
				if (fuelCut.isFuelCut(lastSpeedKmh, lastRpmValue, timestampMs))
				{
					litresPerHour = 0.0;
				}
				if (lastMafTs > 0 && timestampMs > lastMafTs && timestampMs - lastMafTs < 10000L)
				{
					fuelLitres += FuelCalc.integratePerHour(lastLitresPerHour, litresPerHour,
						timestampMs - lastMafTs);
				}
				lastMafTs = timestampMs;
				lastLitresPerHour = litresPerHour;
				break;
			}

			case PID_RPM:
				lastRpmValue = value;
				if (value > maxRpm)
				{
					maxRpm = value;
				}
				break;

			case PID_COOLANT:
				if (value > maxCoolantC)
				{
					maxCoolantC = value;
				}
				break;

			case PID_TP:
				lastTp = value;
				fuelCut.onThrottle(value, lastSpeedKmh, lastRpmValue);
				break;

			case PID_RELATIVE_TP:
				fuelCut.onRelativeThrottle(value, timestampMs);
				break;

			default:
				break;
		}
	}

	/** remember the measured request rate for the current trip */
	public synchronized void setMeasuredRate(double rate)
	{
		measuredRate = rate;
	}

	/** note that the adapter connection dropped */
	public synchronized void noteDisconnected(long timestampMs)
	{
		if (disconnectedSinceMs < 0)
		{
			disconnectedSinceMs = timestampMs;
		}
	}

	/** note that the adapter connection is back */
	public synchronized void noteConnected(long timestampMs)
	{
		if (disconnectedSinceMs >= 0 && timestampMs > disconnectedSinceMs)
		{
			disconnectTotalMs += timestampMs - disconnectedSinceMs;
		}
		disconnectedSinceMs = -1L;
	}

	/**
	 * write everything buffered and refresh the trip row
	 *
	 * @return number of readings written
	 */
	public synchronized int flush()
	{
		int written = 0;
		SQLiteDatabase database = db();
		database.beginTransaction();
		try
		{
			if (!buffer.isEmpty() && tripId > 0)
			{
				SQLiteStatement statement = database.compileStatement(
					"INSERT INTO " + YarisSchema.T_READING
						+ " (trip_id, ts_ms, pid, ofs, value) VALUES (?,?,?,?,?)");
				try
				{
					for (Reading reading : buffer)
					{
						statement.bindLong(1, tripId);
						statement.bindLong(2, reading.ts);
						statement.bindLong(3, reading.pid);
						statement.bindLong(4, reading.ofs);
						statement.bindDouble(5, reading.value);
						statement.executeInsert();
						written++;
					}
				}
				finally
				{
					statement.close();
				}
				buffer.clear();
			}
			if (tripId > 0)
			{
				updateTripRow(database, null, false);
			}
			database.setTransactionSuccessful();
		}
		finally
		{
			database.endTransaction();
		}
		return written;
	}

	/** close the running trip */
	public synchronized void endTrip(long timestampMs, String reason)
	{
		if (tripId <= 0)
		{
			return;
		}
		flush();
		SQLiteDatabase database = db();
		database.beginTransaction();
		try
		{
			if (disconnectedSinceMs >= 0)
			{
				disconnectTotalMs += Math.max(0L, timestampMs - disconnectedSinceMs);
				disconnectedSinceMs = -1L;
			}
			updateTripRow(database, Long.valueOf(timestampMs), true, reason);
			database.setTransactionSuccessful();
		}
		finally
		{
			database.endTransaction();
		}
		persistClosedThrottle();
		Log.i(TAG, "trip closed: " + tripId + " (" + reason + ")");
		tripId = -1L;
	}

	private void updateTripRow(SQLiteDatabase database, Long endedMs, boolean closed)
	{
		updateTripRow(database, endedMs, closed, null);
	}

	private void updateTripRow(SQLiteDatabase database, Long endedMs, boolean closed, String reason)
	{
		ContentValues values = new ContentValues();
		long end = (endedMs == null) ? System.currentTimeMillis() : endedMs.longValue();
		long duration = Math.max(0L, end - startedMs);
		values.put("distance_km", Double.valueOf(distanceKm));
		values.put("fuel_l_est", Double.valueOf(fuelLitres));
		values.put("max_speed_kmh", Double.valueOf(maxSpeedKmh));
		values.put("max_rpm", Double.valueOf(maxRpm));
		values.put("max_coolant_c", Double.valueOf(maxCoolantC));
		values.put("n_total", Long.valueOf(nTotal));
		values.put("n_fast", Long.valueOf(nFast));
		values.put("n_med", Long.valueOf(nMed));
		values.put("n_slow", Long.valueOf(nSlow));
		values.put("requests_per_s", Double.valueOf(measuredRate));
		values.put("disconnect_ms", Long.valueOf(disconnectTotalMs));
		if (duration > 0)
		{
			values.put("avg_speed_kmh", Double.valueOf(distanceKm * 3600000.0 / duration));
			double average = FuelCalc.averageLitresPer100Km(fuelLitres, distanceKm);
			if (!Double.isNaN(average))
			{
				values.put("avg_l_100km", Double.valueOf(average));
			}
		}
		if (endedMs != null)
		{
			values.put("ended_ms", Long.valueOf(end));
			values.put("duration_ms", Long.valueOf(duration));
		}
		if (closed)
		{
			values.put("closed", Integer.valueOf(1));
			values.put("close_reason", reason);
		}
		database.update(YarisSchema.T_TRIP, values, "id = ?",
			new String[]{String.valueOf(tripId)});
	}

	/** remember the name and unit of a PID item the first time it is seen */
	public synchronized void rememberPidItem(int pid, int ofs, String mnemonic, String units)
	{
		ContentValues values = new ContentValues();
		values.put("pid", Integer.valueOf(pid));
		values.put("ofs", Integer.valueOf(ofs));
		values.put("mnemonic", mnemonic);
		values.put("units", units);
		db().insertWithOnConflict(YarisSchema.T_PID_ITEM, null, values,
			SQLiteDatabase.CONFLICT_IGNORE);
	}

	/** record something the app did, for support and for the fault history */
	public synchronized void logEvent(String kind, String detail)
	{
		ContentValues values = new ContentValues();
		values.put("ts_ms", Long.valueOf(System.currentTimeMillis()));
		values.put("kind", kind);
		values.put("detail", detail);
		db().insert(YarisSchema.T_APP_EVENT, null, values);
	}

	/**
	 * close every trip which was never closed, using its last saved reading
	 */
	public synchronized int closeInterruptedTrips()
	{
		int closed = 0;
		SQLiteDatabase database = db();
		Cursor cursor = database.rawQuery(
			"SELECT id, started_ms FROM " + YarisSchema.T_TRIP + " WHERE closed = 0", null);
		try
		{
			while (cursor.moveToNext())
			{
				long id = cursor.getLong(0);
				long start = cursor.getLong(1);
				long last = start;
				Cursor lastCursor = database.rawQuery(
					"SELECT MAX(ts_ms) FROM " + YarisSchema.T_READING + " WHERE trip_id = ?",
					new String[]{String.valueOf(id)});
				try
				{
					if (lastCursor.moveToFirst() && !lastCursor.isNull(0))
					{
						last = lastCursor.getLong(0);
					}
				}
				finally
				{
					lastCursor.close();
				}
				ContentValues values = new ContentValues();
				values.put("ended_ms", Long.valueOf(last));
				values.put("duration_ms", Long.valueOf(Math.max(0L, last - start)));
				values.put("close_reason", TripLogic.REASON_INTERRUPTED);
				values.put("closed", Integer.valueOf(1));
				database.update(YarisSchema.T_TRIP, values, "id = ?",
					new String[]{String.valueOf(id)});
				closed++;
				Log.i(TAG, "closed interrupted trip " + id + " at " + last);
			}
		}
		finally
		{
			cursor.close();
		}
		return closed;
	}

	/**
	 * keep raw readings for 90 days, then only per minute minimum, average and
	 * maximum. Trip totals, fault records and throttle events are kept forever.
	 */
	public synchronized void rollUpAndPrune()
	{
		long threshold = System.currentTimeMillis() - YarisSchema.RAW_RETENTION_MS;
		SQLiteDatabase database = db();
		database.beginTransaction();
		try
		{
			database.execSQL("INSERT OR REPLACE INTO " + YarisSchema.T_READING_MINUTE
				+ " (trip_id, minute_ms, pid, ofs, vmin, vavg, vmax, n)"
				+ " SELECT trip_id, (ts_ms / 60000) * 60000, pid, ofs,"
				+ " MIN(value), AVG(value), MAX(value), COUNT(*)"
				+ " FROM " + YarisSchema.T_READING + " WHERE ts_ms < ?"
				+ " GROUP BY trip_id, (ts_ms / 60000) * 60000, pid, ofs",
				new Object[]{Long.valueOf(threshold)});
			database.delete(YarisSchema.T_READING, "ts_ms < ?",
				new String[]{String.valueOf(threshold)});
			database.setTransactionSuccessful();
		}
		finally
		{
			database.endTransaction();
		}
	}

	/* ------------------------------------------------------------------ */
	/* reading back                                                       */
	/* ------------------------------------------------------------------ */

	/** trips for the trips screen, newest first */
	public synchronized List<TripRow> listTrips(int limit)
	{
		List<TripRow> result = new ArrayList<TripRow>();
		Cursor cursor = db().rawQuery(
			"SELECT id, started_ms, ended_ms, duration_ms, distance_km, fuel_l_est,"
				+ " avg_speed_kmh, max_speed_kmh, max_rpm, max_coolant_c, avg_l_100km,"
				+ " requests_per_s, protocol, close_reason, is_demo"
				+ " FROM " + YarisSchema.T_TRIP + " WHERE closed = 1"
				+ " ORDER BY started_ms DESC LIMIT " + limit, null);
		try
		{
			while (cursor.moveToNext())
			{
				TripRow row = new TripRow();
				row.id = cursor.getLong(0);
				row.startedMs = cursor.getLong(1);
				row.endedMs = cursor.isNull(2) ? 0L : cursor.getLong(2);
				row.durationMs = cursor.isNull(3) ? 0L : cursor.getLong(3);
				row.distanceKm = cursor.isNull(4) ? Double.NaN : cursor.getDouble(4);
				row.fuelLitres = cursor.isNull(5) ? Double.NaN : cursor.getDouble(5);
				row.avgSpeedKmh = cursor.isNull(6) ? Double.NaN : cursor.getDouble(6);
				row.maxSpeedKmh = cursor.isNull(7) ? Double.NaN : cursor.getDouble(7);
				row.maxRpm = cursor.isNull(8) ? Double.NaN : cursor.getDouble(8);
				row.maxCoolantC = cursor.isNull(9) ? Double.NaN : cursor.getDouble(9);
				row.avgLitresPer100Km = cursor.isNull(10) ? Double.NaN : cursor.getDouble(10);
				row.requestsPerSecond = cursor.isNull(11) ? Double.NaN : cursor.getDouble(11);
				row.protocol = cursor.isNull(12) ? null : cursor.getString(12);
				row.closeReason = cursor.isNull(13) ? null : cursor.getString(13);
				row.demo = cursor.getInt(14) != 0;
				result.add(row);
			}
		}
		finally
		{
			cursor.close();
		}
		return result;
	}

	/**
	 * The trip that is being recorded right now, if any. It is read, never
	 * changed: showing it must not close it.
	 *
	 * @return the open trip, or null when nothing is recording
	 */
	public synchronized TripRow getOpenTrip()
	{
		Cursor cursor = db().rawQuery(
			"SELECT id, started_ms, distance_km, fuel_l_est, max_rpm, protocol, is_demo"
				+ " FROM " + YarisSchema.T_TRIP + " WHERE closed = 0"
				+ " ORDER BY started_ms DESC LIMIT 1", null);
		try
		{
			if (!cursor.moveToFirst())
			{
				return null;
			}
			TripRow row = new TripRow();
			row.id = cursor.getLong(0);
			row.startedMs = cursor.getLong(1);
			row.endedMs = 0L;
			row.durationMs = 0L;
			row.distanceKm = cursor.isNull(2) ? Double.NaN : cursor.getDouble(2);
			row.fuelLitres = cursor.isNull(3) ? Double.NaN : cursor.getDouble(3);
			row.maxRpm = cursor.isNull(4) ? Double.NaN : cursor.getDouble(4);
			row.avgSpeedKmh = Double.NaN;
			row.maxSpeedKmh = Double.NaN;
			row.maxCoolantC = Double.NaN;
			row.avgLitresPer100Km = Double.NaN;
			row.requestsPerSecond = Double.NaN;
			row.protocol = cursor.isNull(5) ? null : cursor.getString(5);
			row.demo = cursor.getInt(6) != 0;
			row.recording = true;
			return row;
		}
		finally
		{
			cursor.close();
		}
	}

	/**
	 * Delete one fill up. The calibration is not recalculated here: it is only
	 * ever suggested, and the next look at the screen recomputes it.
	 *
	 * @param fillId the row to delete
	 * @return true when a row was deleted
	 */
	public synchronized boolean deleteFill(long fillId)
	{
		return db().delete(YarisSchema.T_FUEL_FILL, "id = ?",
			new String[]{String.valueOf(fillId)}) > 0;
	}

	/* ------------------------------------------------------------------ */
	/* fuel fills and calibration                                         */
	/* ------------------------------------------------------------------ */

	public synchronized long addFill(long timestampMs, double litres, boolean fullTank,
	                                 Double priceTotal, Double odometerKm, String note)
	{
		ContentValues values = new ContentValues();
		values.put("ts_ms", Long.valueOf(timestampMs));
		values.put("litres", Double.valueOf(litres));
		values.put("full_tank", Integer.valueOf(fullTank ? 1 : 0));
		if (priceTotal != null)
		{
			values.put("price_total", priceTotal);
		}
		if (odometerKm != null)
		{
			values.put("odometer_km", odometerKm);
		}
		values.put("note", note);
		return db().insert(YarisSchema.T_FUEL_FILL, null, values);
	}

	public synchronized List<FuelFill> listFills(int limit)
	{
		List<FuelFill> result = new ArrayList<FuelFill>();
		Cursor cursor = db().rawQuery(
			"SELECT id, ts_ms, litres, full_tank FROM " + YarisSchema.T_FUEL_FILL
				+ " ORDER BY ts_ms DESC LIMIT " + limit, null);
		try
		{
			while (cursor.moveToNext())
			{
				FuelFill row = new FuelFill();
				row.id = cursor.getLong(0);
				row.tsMs = cursor.getLong(1);
				row.litres = cursor.getDouble(2);
				row.fullTank = cursor.getInt(3) != 0;
				result.add(row);
			}
		}
		finally
		{
			cursor.close();
		}
		return result;
	}

	/** key of the closed throttle position learned on this car */
	public static final String META_CLOSED_THROTTLE = "closed_throttle_pct";

	/**
	 * @param key meta key
	 * @return the stored value, or null
	 */
	public synchronized String getMeta(String key)
	{
		Cursor cursor = db().rawQuery(
			"SELECT v FROM " + YarisSchema.T_META + " WHERE k = ?",
			new String[]{key});
		try
		{
			return cursor.moveToFirst() ? cursor.getString(0) : null;
		}
		finally
		{
			cursor.close();
		}
	}

	/**
	 * @param key meta key
	 * @param value value to keep
	 */
	public synchronized void setMeta(String key, String value)
	{
		ContentValues values = new ContentValues();
		values.put("k", key);
		values.put("v", value);
		db().insertWithOnConflict(YarisSchema.T_META, null, values,
			SQLiteDatabase.CONFLICT_REPLACE);
	}

	/** keep the learned closed throttle position for the next run */
	private void persistClosedThrottle()
	{
		double closed = fuelCut.getClosedThrottlePct();
		if (!Double.isNaN(closed))
		{
			setMeta(META_CLOSED_THROTTLE, String.valueOf(closed));
		}
	}

	/** take the closed throttle position of an earlier run back */
	private void restoreClosedThrottle()
	{
		String stored = getMeta(META_CLOSED_THROTTLE);
		if (stored == null)
		{
			return;
		}
		try
		{
			fuelCut.restoreClosed(Double.parseDouble(stored));
		}
		catch (NumberFormatException ignored)
		{
			// a damaged value is simply learned again
		}
	}

	/**
	 * compare the fuel actually put in between the last two full tanks with
	 * what the app estimated for the same trips
	 */
	public synchronized Suggestion suggestCalibration()
	{
		Suggestion suggestion = new Suggestion();
		SQLiteDatabase database = db();
		long[] fullTanks = new long[2];
		int found = 0;
		Cursor cursor = database.rawQuery(
			"SELECT id, ts_ms FROM " + YarisSchema.T_FUEL_FILL
				+ " WHERE full_tank = 1 ORDER BY ts_ms DESC LIMIT 2", null);
		try
		{
			while (cursor.moveToNext() && found < 2)
			{
				fullTanks[found] = cursor.getLong(1);
				found++;
			}
		}
		finally
		{
			cursor.close();
		}
		if (found < 2)
		{
			return suggestion;
		}
		long from = Math.min(fullTanks[0], fullTanks[1]);
		long to = Math.max(fullTanks[0], fullTanks[1]);

		// every fill between the two full tanks counts, partial fills included
		List<FuelFill> fillsBetween = new ArrayList<FuelFill>();
		Cursor fills = database.rawQuery(
			"SELECT ts_ms, litres, full_tank, odometer_km FROM " + YarisSchema.T_FUEL_FILL
				+ " WHERE ts_ms >= ? AND ts_ms <= ?",
			new String[]{String.valueOf(from), String.valueOf(to)});
		try
		{
			while (fills.moveToNext())
			{
				FuelFill fill = new FuelFill();
				fill.tsMs = fills.getLong(0);
				fill.litres = fills.getDouble(1);
				fill.fullTank = fills.getInt(2) != 0;
				fill.odometerKm = fills.isNull(3) ? Double.NaN : fills.getDouble(3);
				fillsBetween.add(fill);
			}
		}
		finally
		{
			fills.close();
		}
		// the earlier full tank is in the list for its odometer reading only; its
		// litres belong to the distance before it, so they are not counted
		fillsBetween = FuelCalibration.selectBetween(fillsBetween, from, to);
		suggestion.actualLitres = FuelCalibration.actualLitresBetween(fillsBetween, from, to);
		suggestion.odometerDeltaKm = FuelCalibration.odometerDelta(fillsBetween, from, to);

		Cursor trips = database.rawQuery(
			"SELECT SUM(fuel_l_est), SUM(distance_km), COUNT(*) FROM " + YarisSchema.T_TRIP
				+ " WHERE closed = 1 AND started_ms > ? AND started_ms <= ?",
			new String[]{String.valueOf(from), String.valueOf(to)});
		try
		{
			if (trips.moveToFirst())
			{
				suggestion.estimatedLitres = trips.isNull(0) ? 0.0 : trips.getDouble(0);
				suggestion.distanceKm = trips.isNull(1) ? 0.0 : trips.getDouble(1);
				suggestion.tripCount = trips.getInt(2);
			}
		}
		finally
		{
			trips.close();
		}

		suggestion.factor = FuelCalibration.suggestFactor(suggestion.actualLitres,
			suggestion.estimatedLitres);
		suggestion.tripsMayBeMissing = FuelCalibration.tripsMayBeMissing(
			suggestion.estimatedLitres, suggestion.distanceKm, suggestion.tripCount,
			suggestion.odometerDeltaKm);
		suggestion.available = suggestion.actualLitres > 0.0;
		return suggestion;
	}

	/**
	 * store a calibration the user confirmed; the uncorrected estimate is never
	 * overwritten
	 */
	public synchronized void applyCalibration(Suggestion suggestion)
	{
		ContentValues values = new ContentValues();
		values.put("actual_l", Double.valueOf(suggestion.actualLitres));
		values.put("est_l", Double.valueOf(suggestion.estimatedLitres));
		values.put("factor", Double.valueOf(suggestion.factor));
		values.put("created_ms", Long.valueOf(System.currentTimeMillis()));
		values.put("applied_ms", Long.valueOf(System.currentTimeMillis()));
		db().insert(YarisSchema.T_FUEL_CALIBRATION, null, values);
	}

	/** @return the factor the user last confirmed, or 1.0 */
	public synchronized double getAppliedFactor()
	{
		Cursor cursor = db().rawQuery(
			"SELECT factor FROM " + YarisSchema.T_FUEL_CALIBRATION
				+ " WHERE applied_ms IS NOT NULL ORDER BY applied_ms DESC LIMIT 1", null);
		try
		{
			if (cursor.moveToFirst() && !cursor.isNull(0))
			{
				return cursor.getDouble(0);
			}
		}
		finally
		{
			cursor.close();
		}
		return 1.0;
	}
}
