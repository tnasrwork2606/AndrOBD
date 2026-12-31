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

import com.fr3ts0n.ecu.prot.obd.ObdProt;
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
public class TripStore implements CarAnswerStore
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
	private static final class Reading implements SaveWindow.Kept
	{
		long ts;
		int pid;
		int ofs;
		double value;

		/** @return when this reading was made, so a mark can write it later */
		@Override
		public long momentMs()
		{
			return ts;
		}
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
		/** the car the trip belongs to, 0 when it is not known yet */
		public long carId;
		/** the name shown for that car, "Car not known yet" when there is none */
		public String carName;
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
	/** the app context, for the messages of the database */
	private final Context context;
	private final boolean demo;
	private SQLiteDatabase db;
	private final List<Reading> buffer = new ArrayList<Reading>();

	private long tripId = -1L;
	private long startedMs;
	/** the trip totals, kept in plain Java so they can be tested */
	private final TripTotals totals = new TripTotals();

	/** his point 9: what is written down, not what is shown or counted */
	private final SaveThrottle saveThrottle = new SaveThrottle();

	/**
	 * His review of 1383992a, point 3a: the readings which are not written now are
	 * held here, so the minute before a mark or a fault can still be written when the
	 * mark comes.
	 */
	private final SaveWindow saveWindow = new SaveWindow();

	/** a test sets this to say which kind of connection it is; the app leaves it null */
	private Boolean canCarOverride;

	/**
	 * @param can true when the adapter reported a CAN protocol, so the saving rule
	 *            of a CAN car applies; a K-line car saves every reading as b13 did
	 */
	public synchronized void setCanCar(boolean can)
	{
		canCarOverride = Boolean.valueOf(can);
	}

	/** @return true when this connection is a CAN one */
	private boolean isCanCar()
	{
		Boolean set = canCarOverride;
		return set != null ? set.booleanValue() : ObdProt.isCanProtocol();
	}
	private long nTotal;
	private long nFast;
	private long nMed;
	private long nSlow;
	private long disconnectedSinceMs = -1L;
	private long disconnectTotalMs;
	private String protocolName;
	private String adapterName;
	private double measuredRate;

	public TripStore(Context context, boolean demoMode)
	{
		this.context = context.getApplicationContext();
		demo = demoMode;
		// the copy for a schema change is taken on the file, before the helper opens
		// it: inside onUpgrade the helper's own transaction blocks the checkpoint
		MigrationGuard.prepare(context.getApplicationContext(),
			YarisStorage.databaseName(demoMode));
		helper = new YarisDb(context.getApplicationContext(),
			YarisStorage.databaseName(demoMode));
	}

	public boolean isDemo()
	{
		return demo;
	}

	/**
	 * The database could not be opened or could not be brought to this version.
	 * The old data is still on disk and untouched; the page says so instead of
	 * closing.
	 */
	public static final class Unavailable extends RuntimeException
	{
		Unavailable(String message, Throwable cause)
		{
			super(message, cause);
		}
	}

	/** true once the database has refused to open on this run */
	private static volatile boolean unavailable;

	/** @return true when the database could not be opened */
	public static boolean isUnavailable()
	{
		return unavailable;
	}

	private synchronized SQLiteDatabase db()
	{
		if (db == null || !db.isOpen())
		{
			try
			{
				db = helper.getWritableDatabase();
			}
			catch (RuntimeException failure)
			{
				unavailable = true;
				String text = MigrationGuard.notice();
				if (text.length() == 0)
				{
					text = context.getString(R.string.db_not_open);
				}
				MigrationGuard.setNotice(text);
				throw new Unavailable(text, failure);
			}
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
		restoreClosedThrottle();
		// the roll up of old readings is not done here any more: it is the long
		// part, and doing it here held back the first readings of the trip which is
		// about to start. The trip service runs it one trip at a time, between ticks.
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
		return startTrip(timestampMs, protocol, adapter, selectedCarId());
	}

	/**
	 * His A after b14: a trip belongs to the car it was driven in, or to no car at all while
	 * that is not known. It must never be written under the car which was chosen last: his
	 * Honda trips were saved under the BMW that way.
	 *
	 * @param carId the car of the trip, 0 when it is not known yet
	 */
	public synchronized long startTrip(long timestampMs, String protocol, String adapter,
	                                    long carId)
	{
		flush();
		tripId = -1L;
		startedMs = timestampMs;
		totals.reset();
		/* His review of 1383992a, point 3b: the windows and the fault flag belong to
		   the trip which opened them, so a new trip starts without them. */
		saveThrottle.reset();
		saveWindow.reset();
		nTotal = 0;
		nFast = 0;
		nMed = 0;
		nSlow = 0;
		disconnectedSinceMs = -1L;
		disconnectTotalMs = 0L;
		measuredRate = 0.0;
		protocolName = protocol;
		adapterName = adapter;

		ContentValues values = new ContentValues();
		values.put("started_ms", Long.valueOf(timestampMs));
		values.put("car_id", Long.valueOf(carId));
		values.put("protocol", protocol);
		values.put("adapter", adapter);
		values.put("is_demo", Integer.valueOf(demo ? 1 : 0));
		values.put("closed", Integer.valueOf(0));
		tripId = db().insert(YarisSchema.T_TRIP, null, values);
		Log.i(TAG, "trip started: " + tripId);
		return tripId;
	}

	/** @return when the running trip started, 0 when none is recording */
	public synchronized long getTripStartedMs()
	{
		return startedMs;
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
		/* His review of 1383992a, point 3c: nTotal counts every answer, as b13 did,
		   so the answers per second on the Trips page do not fall when fewer rows are
		   written. What is written down is the save rule's business alone. */
		nTotal++;
		/* His point 9: the rule decides what is written down. The totals below are
		   fed every answer whatever the rule says, so the gauges and the trip totals
		   do not change; a K-line car keeps every reading, as b13 did. */
		if (saveThrottle.shouldSave(isCanCar(), pid, timestampMs))
		{
			buffer.add(reading);
		}
		else
		{
			/* his point 3a: not written now, but kept in memory for one minute, so the
			   minute before a mark is still there when the mark comes */
			saveWindow.offer(reading);
		}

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

		totals.add(timestampMs, pid, value);
	}

	/**
	 * @param now current time
	 * @param demo true when the demo database is in use
	 * @return what the cockpit shows of the running trip
	 */
	public synchronized TripSnapshot snapshot(long now, boolean demo)
	{
		boolean running = tripId > 0;
		double distance = totals.hasDistance() ? totals.getDistanceKm() : Double.NaN;
		double fuel = totals.hasFuel() ? totals.getFuelLitres() : Double.NaN;
		double per100 = Double.NaN;
		if (totals.hasDistance() && totals.hasFuel())
		{
			per100 = FuelCalc.averageLitresPer100Km(totals.getFuelLitres(),
				totals.getDistanceKm());
		}
		return new TripSnapshot(distance, fuel, per100,
			totals.hasFuel() ? totals.getLitresPerHour() : Double.NaN,
			running, demo, false, running && totals.isFuelCut(now), false);
	}

	/** remember the measured request rate for the current trip */
	public synchronized void setMeasuredRate(double rate)
	{
		measuredRate = rate;
	}

	/** @return answers a second the adapter really delivered on this trip */
	public synchronized double getMeasuredRate()
	{
		return measuredRate;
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

	/**
	 * His review of 1383992a, point 3a: a reading which was held for a mark is older
	 * than the readings which came after the mark, so it goes into the buffer where it
	 * belongs in time instead of at the end.
	 *
	 * @param reading the reading to write with the others
	 */
	private void addInTimeOrder(Reading reading)
	{
		int at = buffer.size();
		while (at > 0 && buffer.get(at - 1).ts > reading.ts)
		{
			at--;
		}
		buffer.add(at, reading);
	}

	/** close the running trip */
	public synchronized void endTrip(long timestampMs, String reason)
	{
		if (tripId <= 0)
		{
			return;
		}
		flush();
		/* his point 3a: the readings held for a trip which has ended are not written
		   into the next one */
		saveWindow.reset();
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
		// a total which was never measured stays empty, so the screen can say
		// "No data" instead of showing a zero that was never read
		putTotal(values, "distance_km", totals.hasDistance(), totals.getDistanceKm());
		putTotal(values, "fuel_l_est", totals.hasFuel(), totals.getFuelLitres());
		putTotal(values, "max_speed_kmh", totals.hasSpeed(), totals.getMaxSpeedKmh());
		putTotal(values, "max_rpm", totals.hasRpm(), totals.getMaxRpm());
		putTotal(values, "max_coolant_c", totals.hasCoolant(), totals.getMaxCoolantC());
		values.put("n_total", Long.valueOf(nTotal));
		values.put("n_fast", Long.valueOf(nFast));
		values.put("n_med", Long.valueOf(nMed));
		values.put("n_slow", Long.valueOf(nSlow));
		// the average of the whole trip, so a trip never shows 0.0 per second
		values.put("requests_per_s", Double.valueOf(
			averageRate(nTotal, duration, measuredRate)));
		values.put("disconnect_ms", Long.valueOf(disconnectTotalMs));
		if (duration > 0 && totals.hasDistance())
		{
			values.put("avg_speed_kmh",
				Double.valueOf(totals.getDistanceKm() * 3600000.0 / duration));
			double average = FuelCalc.averageLitresPer100Km(totals.getFuelLitres(),
				totals.getDistanceKm());
			if (totals.hasFuel() && !Double.isNaN(average))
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

	/** write a total, or leave the column empty when it was never measured */
	private static void putTotal(ContentValues values, String column, boolean measured, double value)
	{
		if (measured && !Double.isNaN(value))
		{
			values.put(column, Double.valueOf(value));
		}
		else
		{
			values.putNull(column);
		}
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

	/**
	 * @param limit how many lines
	 * @return the newest lines of the stall log, newest first
	 */
	public synchronized List<StallLog.Event> lastStallEvents(int limit)
	{
		List<StallLog.Event> events = new ArrayList<StallLog.Event>();
		Cursor cursor = db().rawQuery(
			"SELECT ts_ms, kind, detail FROM " + YarisSchema.T_APP_EVENT
				+ " WHERE kind IN (?, ?, ?, ?, ?) ORDER BY ts_ms DESC LIMIT " + limit,
			StallLog.KINDS);
		try
		{
			while (cursor.moveToNext())
			{
				events.add(new StallLog.Event(cursor.getLong(0), cursor.getString(1),
					cursor.getString(2)));
			}
		}
		finally
		{
			cursor.close();
		}
		return events;
	}

	/** record something the app did, for support and for the fault history */
	/**
	 * His point 3 after the eight: a mark and a log line written while a trip runs belong to
	 * that trip's car, and to no car while the trip has none yet. Without this they took the
	 * schema's default, which is the first car - the Yaris - so a mark made in a recognised
	 * BMW trip was saved under the Yaris for ever, because moveTripToCar() only repairs what
	 * was saved before the move.
	 *
	 * @return the car of the running trip, 0 when no trip runs or its car is not known
	 */
	private long carOfTheRunningTrip()
	{
		long tripId = getTripId();
		return tripId > 0L ? carIdOfTrip(tripId) : 0L;
	}

	public synchronized void logEvent(String kind, String detail)
	{
		ContentValues values = new ContentValues();
		values.put("ts_ms", Long.valueOf(System.currentTimeMillis()));
		values.put("kind", kind);
		values.put("detail", detail);
		// his point 3 after the eight: the event belongs to the car of the trip which is
		// running, or to no car, never to the car which was chosen last
		values.put("car_id", Long.valueOf(carOfTheRunningTrip()));
		db().insert(YarisSchema.T_APP_EVENT, null, values);
	}

	/**
	 * Save a mark at once. A mark is the moment itself, so it is never held in
	 * the reading buffer: the app may be killed a second later.
	 *
	 * @param mark the moment to save
	 * @return the id of the saved row
	 */
	public synchronized long addMark(TripMark mark)
	{
		/* His point 9: sixty seconds either side of a mark are kept in full, and for
		   a fault only around the first moment it is seen in the trip - otherwise a
		   fault which stays set would keep every reading of the whole trip. */
		boolean windowOpened = true;
		if (TripMark.KIND_FAULT.equals(mark.kind))
		{
			/* his second fix after cee5254b: only the first fault of a trip opens its
			   window, and only then are the held readings written */
			windowOpened = saveThrottle.openFaultWindow(mark.tsMs);
		}
		else
		{
			saveThrottle.openWindow(mark.tsMs);
		}
		/* his point 3a: the readings which were held for this moment are written now,
		   in time order, and they leave the window, so nothing is written twice */
		SaveWindow.Kept[] heldForTheMark = windowOpened
			? saveWindow.moment(mark.tsMs) : new SaveWindow.Kept[0];
		for (int i = 0; i < heldForTheMark.length; i++)
		{
			addInTimeOrder((Reading) heldForTheMark[i]);
		}
		if (heldForTheMark.length > 0)
		{
			Log.i(TAG, "readings written around a mark: " + heldForTheMark.length);
		}
		ContentValues values = new ContentValues();
		values.put("ts_ms", Long.valueOf(mark.tsMs));
		values.put("kind", mark.kind);
		values.put("detail", mark.toDetail());
		// his point 3 after the eight: a mark belongs to the car of its trip, or to none
		values.put("car_id", Long.valueOf(carOfTheRunningTrip()));
		long id = db().insert(YarisSchema.T_APP_EVENT, null, values);
		Log.i(TAG, "mark saved: " + mark.kind + " at " + mark.tsMs);
		return id;
	}

	/**
	 * Add a note to a mark which is already stored, in the same row.
	 *
	 * @param tsMs the moment of the mark
	 * @param kind the kind of the mark
	 * @param mark the mark with its note
	 * @return true when a row was changed
	 */
	public synchronized boolean updateMarkNote(long tsMs, String kind, TripMark mark)
	{
		ContentValues values = new ContentValues();
		values.put("detail", mark.toDetail());
		int changed = db().update(YarisSchema.T_APP_EVENT, values, "ts_ms = ? AND kind = ?",
			new String[]{String.valueOf(tsMs), kind});
		Log.i(TAG, "mark note saved: " + changed);
		return changed > 0;
	}

	/**
	 * @param fromMs start of the trip
	 * @param toMs end of the trip
	 * @return the marks of that trip, oldest first
	 */
	public synchronized List<TripMark> listMarks(long fromMs, long toMs)
	{
		List<TripMark> marks = new ArrayList<TripMark>();
		Cursor cursor = db().rawQuery(
			"SELECT ts_ms, kind, detail FROM " + YarisSchema.T_APP_EVENT
				+ " WHERE ts_ms >= ? AND ts_ms <= ? AND kind IN (?, ?, ?)"
				+ " ORDER BY ts_ms",
			new String[]{String.valueOf(fromMs), String.valueOf(toMs),
				TripMark.KIND_FAULT, TripMark.KIND_LAMP_AT_START, TripMark.KIND_MANUAL});
		try
		{
			while (cursor.moveToNext())
			{
				marks.add(TripMark.fromDetail(cursor.getLong(0), cursor.getString(1),
					cursor.getString(2)));
			}
		}
		finally
		{
			cursor.close();
		}
		return marks;
	}

	/**
	 * The marks of one trip. A moment marked after the engine stopped is still
	 * this trip's moment, so the range reaches {@link TripLogic#END_GRACE_MS} past
	 * the end of the trip, and never as far as the next trip.
	 *
	 * @param tripId the trip
	 * @param fromMs when it started
	 * @param endMs when it ended, or now while it is recording
	 * @return the marks of that trip, oldest first
	 */
	public synchronized List<TripMark> listMarksOfTrip(long tripId, long fromMs, long endMs)
	{
		long nextStart = Long.MAX_VALUE;
		Cursor cursor = db().rawQuery(
			"SELECT MIN(started_ms) FROM " + YarisSchema.T_TRIP
				+ " WHERE started_ms > ? AND id <> ?",
			new String[]{String.valueOf(fromMs), String.valueOf(tripId)});
		try
		{
			if (cursor.moveToFirst() && !cursor.isNull(0))
			{
				nextStart = cursor.getLong(0);
			}
		}
		finally
		{
			cursor.close();
		}
		return listMarks(fromMs, marksLimit(endMs, nextStart));
	}

	/**
	 * How far the moments of a trip reach. The engine may stop before he taps the
	 * button, so the moments go on for the grace time after the last reading, but
	 * never into the trip which follows.
	 *
	 * @param endMs when the trip ended
	 * @param nextTripStartMs when the next trip started, or Long.MAX_VALUE
	 * @return the last moment which still belongs to this trip
	 */
	public static long marksLimit(long endMs, long nextTripStartMs)
	{
		return Math.min(endMs + TripLogic.END_GRACE_MS, nextTripStartMs);
	}

	/**
	 * @param fromMs start of the trip
	 * @param toMs end of the trip
	 * @return the times of the marks of that trip, for the cleanup
	 */
	public synchronized long[] markTimes(long fromMs, long toMs)
	{
		List<TripMark> marks = listMarks(fromMs, toMs);
		long[] times = new long[marks.size()];
		for (int i = 0; i < marks.size(); i++)
		{
			times[i] = marks.get(i).tsMs;
		}
		return times;
	}

	/**
	 * The raw readings of a trip, oldest first. The graph loads this off the
	 * screen's thread, so a two hour trip never freezes a page.
	 *
	 * @param tripId the trip
	 * @return every stored reading of that trip
	 */
	public synchronized List<TripSeries.Sample> listReadings(long tripId)
	{
		List<TripSeries.Sample> samples = new ArrayList<TripSeries.Sample>();
		Cursor cursor = db().rawQuery(
			"SELECT ts_ms, pid, ofs, value FROM " + YarisSchema.T_READING
				+ " WHERE trip_id = ? ORDER BY ts_ms",
			new String[]{String.valueOf(tripId)});
		try
		{
			while (cursor.moveToNext())
			{
				samples.add(new TripSeries.Sample(cursor.getLong(0), cursor.getInt(1),
					cursor.getInt(2), cursor.getDouble(3)));
			}
		}
		finally
		{
			cursor.close();
		}
		return samples;
	}

	/** one rolled up minute of one variable */
	public static final class MinuteRow
	{
		public long minuteMs;
		public int pid;
		public int ofs;
		public double min;
		public double avg;
		public double max;
		public int count;
	}

	/**
	 * @param tripId the trip
	 * @return the per minute rows of a trip which is older than the raw data,
	 *         oldest first
	 */
	public synchronized List<MinuteRow> listMinutes(long tripId)
	{
		List<MinuteRow> rows = new ArrayList<MinuteRow>();
		Cursor cursor = db().rawQuery(
			"SELECT minute_ms, pid, ofs, vmin, vavg, vmax, n FROM "
				+ YarisSchema.T_READING_MINUTE + " WHERE trip_id = ? ORDER BY minute_ms",
			new String[]{String.valueOf(tripId)});
		try
		{
			while (cursor.moveToNext())
			{
				MinuteRow row = new MinuteRow();
				row.minuteMs = cursor.getLong(0);
				row.pid = cursor.getInt(1);
				row.ofs = cursor.getInt(2);
				row.min = cursor.getDouble(3);
				row.avg = cursor.getDouble(4);
				row.max = cursor.getDouble(5);
				row.count = cursor.getInt(6);
				rows.add(row);
			}
		}
		finally
		{
			cursor.close();
		}
		return rows;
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

	/** @return the oldest trip which still has raw readings past the cutoff, 0 when none */
	public synchronized long oldestTripToClean(long threshold)
	{
		// a trip whose only old readings are the ones near a mark is finished: without
		// the same mark windows as the drop, the same trip came back for ever and the
		// trips behind it were never cleaned
		Cursor cursor = db().rawQuery(YarisSchema.OLDEST_TRIP_TO_CLEAN_SQL,
			new String[]{String.valueOf(threshold), TripMark.KIND_FAULT,
				TripMark.KIND_LAMP_AT_START, TripMark.KIND_MANUAL,
				String.valueOf(ReadingRetention.MARK_WINDOW_MS)});
		try
		{
			return cursor.moveToNext() ? cursor.getLong(0) : 0L;
		}
		finally
		{
			cursor.close();
		}
	}

	/**
	 * One step of the cleanup: one trip, one transaction, the three statements of
	 * the roll up and the drop of the same readings. If the app is closed in the
	 * middle, the transaction is not there at all, so no reading is lost and
	 * nothing is counted twice; the step simply runs again.
	 *
	 * @param tripId the trip to clean
	 * @param threshold readings older than this are rolled up and dropped
	 * @return true when the step ran
	 */
	public synchronized boolean cleanOneTrip(long tripId, long threshold)
	{
		SQLiteDatabase database = db();
		database.beginTransaction();
		try
		{
			database.execSQL(YarisSchema.ROLLUP_UPDATE_TRIP_SQL,
				rollupUpdateArgs(threshold, tripId));
			database.execSQL(YarisSchema.ROLLUP_INSERT_TRIP_SQL,
				new Object[]{Long.valueOf(threshold), Long.valueOf(tripId)});
			database.execSQL(YarisSchema.PRUNE_TRIP_SQL,
				new Object[]{Long.valueOf(tripId), Long.valueOf(threshold),
					TripMark.KIND_FAULT, TripMark.KIND_LAMP_AT_START, TripMark.KIND_MANUAL,
					Long.valueOf(ReadingRetention.MARK_WINDOW_MS)});
			database.setTransactionSuccessful();
		}
		finally
		{
			database.endTransaction();
		}
		return true;
	}

	/**
	 * The values for {@link YarisSchema#ROLLUP_UPDATE_TRIP_SQL}, in the order the
	 * statement asks for them.
	 * <p>
	 * The trip id is not the last one: the four sub-selects of the SET clause come
	 * first, then the WHERE of the row, then the two sub-selects which keep the
	 * guard. Binding the trip id last made every update touch no row at all, so a
	 * minute which was already there was never refreshed.
	 *
	 * @param threshold readings older than this are rolled up
	 * @param tripId the trip whose minutes are updated
	 * @return the seven values, in the order of the statement
	 */
	static Object[] rollupUpdateArgs(long threshold, long tripId)
	{
		// 0..3 the SET sub-selects, 4 the row's own trip, 5..6 the guard sub-selects
		return new Object[]{Long.valueOf(threshold), Long.valueOf(threshold),
			Long.valueOf(threshold), Long.valueOf(threshold), Long.valueOf(tripId),
			Long.valueOf(threshold), Long.valueOf(threshold)};
	}

	/** @return true when a full cleanup has finished on that day already */
	public synchronized boolean cleanupDoneOn(long dayMs)
	{
		return getMetaMs(META_CLEANUP_DAY) == dayMs;
	}

	/** remember the day a full cleanup finished on */
	public synchronized void markCleanupDone(long dayMs)
	{
		setMeta(META_CLEANUP_DAY, String.valueOf(dayMs));
	}

	/** @return when the last full cleanup finished, 0 when it never did */
	public synchronized long lastCleanupDoneMs()
	{
		return getMetaMs(META_CLEANUP_DAY);
	}

	/** one car, as the pages show it */
	public static final class Car
	{
		public final long id;
		public final String name;
		public final Integer engineCc;
		public final String fingerprint;

		Car(long id, String name, Integer engineCc, String fingerprint)
		{
			this.id = id;
			this.name = name;
			this.engineCc = engineCc;
			this.fingerprint = fingerprint;
		}
	}

	/** the car the pages show and new trips are written to */
	private static final String META_SELECTED_CAR = "car_selected";
	/** the car he answered for, waiting for the trip to be written */
	private long pendingCarId;

	/** @return every car, the Yaris first */
	public synchronized java.util.List<Car> cars()
	{
		java.util.List<Car> out = new java.util.ArrayList<>();
		android.database.Cursor cursor = db().rawQuery(
			"SELECT id, name, engine_cc, fingerprint FROM " + YarisSchema.T_CAR + " ORDER BY id",
			null);
		try
		{
			while (cursor.moveToNext())
			{
				out.add(new Car(cursor.getLong(0), cursor.getString(1),
					cursor.isNull(2) ? null : Integer.valueOf(cursor.getInt(2)),
					cursor.isNull(3) ? null : cursor.getString(3)));
			}
		}
		finally
		{
			cursor.close();
		}
		return out;
	}

	/** @return the id of the car the pages show */
	public synchronized long selectedCarId()
	{
		long id = getMetaMs(META_SELECTED_CAR);
		return id > 0 ? id : 1L;
	}

	/** @param carId the car the pages show from now on */
	public synchronized void setSelectedCarId(long carId)
	{
		setMeta(META_SELECTED_CAR, String.valueOf(carId));
	}

	/** the name shown for a trip whose car is not known yet */
	public static final String CAR_NOT_KNOWN = "Car not known yet";

	/** @return the name of that car, or the first car's name when it is gone */
	public synchronized String carName(long carId)
	{
		if (carId <= 0L)
		{
			// his A after b14: never the name of a car which was only chosen last
			return CAR_NOT_KNOWN;
		}
		android.database.Cursor cursor = db().rawQuery(
			"SELECT name FROM " + YarisSchema.T_CAR + " WHERE id = ?",
			new String[]{String.valueOf(carId)});
		try
		{
			if (cursor.moveToNext())
			{
				return cursor.getString(0);
			}
		}
		finally
		{
			cursor.close();
		}
		return "Yaris";
	}

	/**
	 * @param name the car's name
	 * @param engineCc its engine size in cc, or null when it is not known
	 * @return the new car's id
	 */
	public synchronized long addCar(String name, Integer engineCc)
	{
		android.content.ContentValues values = new android.content.ContentValues();
		values.put("name", name);
		if (engineCc != null)
		{
			values.put("engine_cc", engineCc);
		}
		values.put("created_ms", Long.valueOf(System.currentTimeMillis()));
		return db().insert(YarisSchema.T_CAR, null, values);
	}

	/** @param carId the car @param name its new name */
	public synchronized void renameCar(long carId, String name)
	{
		android.content.ContentValues values = new android.content.ContentValues();
		values.put("name", name);
		db().update(YarisSchema.T_CAR, values, "id = ?", new String[]{String.valueOf(carId)});
	}

	/** @param carId the car @param engineCc its engine size in cc, or null to clear it */
	public synchronized void setEngineCc(long carId, Integer engineCc)
	{
		android.content.ContentValues values = new android.content.ContentValues();
		if (engineCc == null)
		{
			values.putNull("engine_cc");
		}
		else
		{
			values.put("engine_cc", engineCc);
		}
		db().update(YarisSchema.T_CAR, values, "id = ?", new String[]{String.valueOf(carId)});
	}

	/** @param carId the car @param fingerprint what that car answers @return the cars which match */
	public synchronized java.util.List<Long> carsMatching(String fingerprint)
	{
		java.util.List<Long> ids = new java.util.ArrayList<>();
		java.util.List<String> known = new java.util.ArrayList<>();
		java.util.List<Car> all = cars();
		java.util.List<Integer> numeric = new java.util.ArrayList<>();
		for (Car car : all)
		{
			numeric.add(Integer.valueOf((int) car.id));
			known.add(car.fingerprint);
		}
		for (Integer id : CarFingerprint.matches(fingerprint, numeric, known))
		{
			ids.add(Long.valueOf(id.longValue()));
		}
		return ids;
	}

	/** @param carId the car @param fingerprint what it answered */
	public synchronized void setCarFingerprint(long carId, String fingerprint)
	{
		android.content.ContentValues values = new android.content.ContentValues();
		values.put("fingerprint", fingerprint);
		db().update(YarisSchema.T_CAR, values, "id = ?", new String[]{String.valueOf(carId)});
	}

	/**
	 * Move a trip, and every row which belongs to it, to another car: the trip,
	 * its fault reads, its throttle events and its marks. A fault which was seen
	 * only in this trip moves with it; one which was also seen in another trip of
	 * the old car stays there and is created or updated for the new car.
	 *
	 * @param tripId the trip
	 * @param carId the car it belongs to from now on
	 */
	/**
	 * His A and G after b14: a trip which does not exist belongs to no car, so nothing may
	 * fall back to the first car and report the Yaris for a trip which is not there.
	 *
	 * @param tripId the trip
	 * @return the car it belongs to, 0 when it has none or the trip does not exist
	 */
	public synchronized long carIdOfTrip(long tripId)
	{
		Cursor cursor = db().rawQuery("SELECT car_id FROM " + YarisSchema.T_TRIP
			+ " WHERE id = ?", new String[]{String.valueOf(tripId)});
		try
		{
			if (cursor.moveToNext() && !cursor.isNull(0))
			{
				return cursor.getLong(0);
			}
		}
		finally
		{
			cursor.close();
		}
		return 0L;
	}

	public synchronized void moveTripToCar(long tripId, long carId)
	{
		SQLiteDatabase database = db();
		String id = String.valueOf(tripId);
		String car = String.valueOf(carId);
		database.beginTransaction();
		try
		{
			long oldCar = 0L;
			Cursor own = database.rawQuery("SELECT car_id FROM " + YarisSchema.T_TRIP
				+ " WHERE id = ?", new String[]{id});
			try
			{
				if (own.moveToNext())
				{
					oldCar = own.getLong(0);
				}
			}
			finally
			{
				own.close();
			}
			ContentValues values = new ContentValues();
			values.put("car_id", Long.valueOf(carId));
			database.update(YarisSchema.T_TRIP, values, "id = ?", new String[]{id});
			database.update(YarisSchema.T_FAULT_READ, values, "trip_id = ?", new String[]{id});
			database.update(YarisSchema.T_THROTTLE_EVENT, values, "trip_id = ?", new String[]{id});
			// the marks of that trip: a mark is stored with its time, and the trip
			// which holds it is the one running at that time
			Cursor span = database.rawQuery("SELECT started_ms, ended_ms FROM "
				+ YarisSchema.T_TRIP + " WHERE id = ?", new String[]{id});
			long from;
			long to;
			try
			{
				if (!span.moveToNext())
				{
					return;
				}
				from = span.getLong(0);
				to = span.isNull(1) ? System.currentTimeMillis() : span.getLong(1);
			}
			finally
			{
				span.close();
			}
			database.execSQL("UPDATE " + YarisSchema.T_APP_EVENT + " SET car_id = ?"
					+ " WHERE ts_ms >= ? AND ts_ms <= ?",
				new Object[]{Long.valueOf(carId), Long.valueOf(from), Long.valueOf(to)});
			/* the codes read in that trip: move a fault which only that trip saw. His
			   point 3 after the eight: also when the trip had no car yet (0), because a
			   fault first seen in a trip whose car was not known was left behind under
			   the schema's default car and never followed the trip. */
			if (oldCar != carId)
			{
				Cursor codes = database.rawQuery("SELECT DISTINCT detail FROM "
					+ YarisSchema.T_FAULT_READ + " WHERE trip_id = ? AND detail IS NOT NULL",
					new String[]{id});
				try
				{
					while (codes.moveToNext())
					{
						String code = codes.getString(0);
						Cursor others = database.rawQuery("SELECT COUNT(*) FROM "
								+ YarisSchema.T_FAULT_READ + " WHERE car_id = ? AND detail = ?"
								+ " AND trip_id IS NOT NULL AND trip_id <> ?",
							new String[]{String.valueOf(oldCar), code, id});
						boolean seenElsewhere;
						try
						{
							seenElsewhere = others.moveToNext() && others.getInt(0) > 0;
						}
						finally
						{
							others.close();
						}
						Cursor codeRows = database.rawQuery("SELECT id FROM "
								+ YarisSchema.T_FAULT + " WHERE car_id = ? AND code = ?",
							new String[]{String.valueOf(oldCar), code});
						java.util.List<Long> sources = new ArrayList<Long>();
						try
						{
							while (codeRows.moveToNext())
							{
								sources.add(Long.valueOf(codeRows.getLong(0)));
							}
						}
						finally
						{
							codeRows.close();
						}
						for (Long sourceId : sources)
						{
							mergeFaultInto(database, sourceId.longValue(), carId,
								seenElsewhere ? false : true, from, to);
						}
					}
				}
				finally
				{
					codes.close();
				}
			}
			database.setTransactionSuccessful();
		}
		finally
		{
			database.endTransaction();
		}
	}

	/**
	 * Record that a code was seen on a car. One row per car, code, type and
	 * computer: a code first seen without an address keeps its row and takes the
	 * address when it is known, instead of a second row appearing.
	 *
	 * @param carId the car
	 * @param code the code
	 * @param codeType stored, pending or permanent
	 * @param ecu the computer which sent it, may be empty when it is not known
	 * @param tsMs when it was seen
	 * @return the id of the row
	 */
	public synchronized long noteFault(long carId, String code, String codeType, String ecu,
	                                   long tsMs)
	{
		SQLiteDatabase database = db();
		String address = EcuAddress.canonical(ecu);
		String car = String.valueOf(carId);
		database.beginTransaction();
		try
		{
			// the row without an address is the same code, so it takes the address
			if (EcuAddress.known(address))
			{
				database.execSQL("UPDATE " + YarisSchema.T_FAULT + " SET ecu = ?"
						+ " WHERE car_id = ? AND code = ? AND code_type = ? AND ecu = ''",
					new Object[]{address, Long.valueOf(carId), code, codeType});
			}
			Cursor existing = database.rawQuery("SELECT id, trips_seen FROM "
					+ YarisSchema.T_FAULT + " WHERE car_id = ? AND code = ? AND code_type = ?"
					+ " AND ecu = ?",
				new String[]{car, code, codeType, address});
			long id = 0L;
			int trips = 0;
			try
			{
				if (existing.moveToNext())
				{
					id = existing.getLong(0);
					trips = existing.getInt(1);
				}
			}
			finally
			{
				existing.close();
			}
			if (id == 0L)
			{
				ContentValues values = new ContentValues();
				values.put("car_id", Long.valueOf(carId));
				values.put("code", code);
				values.put("code_type", codeType);
				values.put("ecu", address);
				values.put("first_seen_ms", Long.valueOf(tsMs));
				values.put("last_seen_ms", Long.valueOf(tsMs));
				values.put("status", "active");
				values.put("status_ms", Long.valueOf(tsMs));
				id = database.insert(YarisSchema.T_FAULT, null, values);
			}
			else
			{
				database.execSQL("UPDATE " + YarisSchema.T_FAULT
						+ " SET last_seen_ms = ?, status = 'active', status_ms = ?"
						+ " WHERE id = ?",
					new Object[]{Long.valueOf(tsMs), Long.valueOf(tsMs), Long.valueOf(id)});
			}
			database.setTransactionSuccessful();
			return id;
		}
		finally
		{
			database.endTransaction();
		}
	}

	/**
	 * Give a code of one car to another car, merging with the row the other car
	 * already has: the earliest first seen, the latest last seen, the trips counted
	 * once, and every fault window moved to the row which stays.
	 *
	 * @param database the open database, inside a transaction
	 * @param sourceId the row of the old car
	 * @param carId the car which takes the code
	 * @param move true to move the row, false to copy it and leave it on the old car
	 */
	private void mergeFaultInto(SQLiteDatabase database, long sourceId, long carId, boolean move,
	                            long windowFrom, long windowTo)
	{
		Cursor source = database.rawQuery("SELECT code, code_type, ecu, description,"
				+ " first_seen_ms, last_seen_ms, trips_seen, status, status_ms, origin FROM "
				+ YarisSchema.T_FAULT + " WHERE id = ?", new String[]{String.valueOf(sourceId)});
		String code;
		String codeType;
		String ecu;
		String description;
		long firstSeen;
		long lastSeen;
		int trips;
		String status;
		long statusMs;
		String origin;
		try
		{
			if (!source.moveToNext())
			{
				return;
			}
			code = source.getString(0);
			codeType = source.getString(1);
			ecu = source.getString(2);
			description = source.isNull(3) ? null : source.getString(3);
			firstSeen = source.isNull(4) ? 0L : source.getLong(4);
			lastSeen = source.isNull(5) ? 0L : source.getLong(5);
			trips = source.getInt(6);
			status = source.getString(7);
			statusMs = source.isNull(8) ? 0L : source.getLong(8);
			origin = source.getString(9);
		}
		finally
		{
			source.close();
		}
		Cursor target = database.rawQuery("SELECT id, first_seen_ms, last_seen_ms, trips_seen"
				+ " FROM " + YarisSchema.T_FAULT
				+ " WHERE car_id = ? AND code = ? AND code_type = ? AND ecu = ?",
			new String[]{String.valueOf(carId), code, codeType, ecu});
		long targetId = 0L;
		long targetFirst = 0L;
		long targetLast = 0L;
		int targetTrips = 0;
		try
		{
			if (target.moveToNext())
			{
				targetId = target.getLong(0);
				targetFirst = target.isNull(1) ? 0L : target.getLong(1);
				targetLast = target.isNull(2) ? 0L : target.getLong(2);
				targetTrips = target.getInt(3);
			}
		}
		finally
		{
			target.close();
		}
		if (targetId == 0L)
		{
			if (move)
			{
				// the row itself changes hands, so its windows follow without a copy
				ContentValues values = new ContentValues();
				values.put("car_id", Long.valueOf(carId));
				database.update(YarisSchema.T_FAULT, values, "id = ?",
					new String[]{String.valueOf(sourceId)});
			}
			else
			{
				ContentValues values = new ContentValues();
				values.put("car_id", Long.valueOf(carId));
				values.put("code", code);
				values.put("code_type", codeType);
				values.put("ecu", ecu);
				values.put("description", description);
				values.put("first_seen_ms", Long.valueOf(firstSeen));
				values.put("last_seen_ms", Long.valueOf(lastSeen));
				values.put("trips_seen", Integer.valueOf(trips));
				values.put("status", status);
				values.put("status_ms", Long.valueOf(statusMs));
				values.put("origin", origin);
				database.insert(YarisSchema.T_FAULT, null, values);
			}
			return;
		}
		// the other car already has that code: one row, with what both know
		long first = targetFirst > 0L && firstSeen > 0L ? Math.min(targetFirst, firstSeen)
			: Math.max(targetFirst, firstSeen);
		long last = Math.max(targetLast, lastSeen);
		ContentValues merged = new ContentValues();
		merged.put("first_seen_ms", Long.valueOf(first));
		merged.put("last_seen_ms", Long.valueOf(last));
		// the number of trips is counted from the readings of that car, not copied
		merged.put("trips_seen", Integer.valueOf(tripsSeen(database, carId, code)));
		database.update(YarisSchema.T_FAULT, merged, "id = ?",
			new String[]{String.valueOf(targetId)});
		// only the readings around the moments of the moved trip go with it: the
		// old car keeps the windows of its other trips
		if (move)
		{
			database.execSQL("UPDATE " + YarisSchema.T_FAULT_WINDOW + " SET fault_id = ?"
					+ " WHERE fault_id = ?",
				new Object[]{Long.valueOf(targetId), Long.valueOf(sourceId)});
			database.delete(YarisSchema.T_FAULT, "id = ?", new String[]{String.valueOf(sourceId)});
		}
		else
		{
			database.execSQL("INSERT INTO " + YarisSchema.T_FAULT_WINDOW
					+ " (fault_id, ts_ms, pid, ofs, value)"
					+ " SELECT ?, ts_ms, pid, ofs, value FROM " + YarisSchema.T_FAULT_WINDOW
					+ " WHERE fault_id = ? AND ts_ms >= ? AND ts_ms <= ?",
				new Object[]{Long.valueOf(targetId), Long.valueOf(sourceId),
					Long.valueOf(windowFrom), Long.valueOf(windowTo)});
		}
	}

	/**
	 * @param database the open database
	 * @param carId the car
	 * @param code the code
	 * @return the number of that car's trips which read that code
	 */
	private static int tripsSeen(SQLiteDatabase database, long carId, String code)
	{
		Cursor cursor = database.rawQuery("SELECT COUNT(DISTINCT trip_id) FROM "
				+ YarisSchema.T_FAULT_READ + " WHERE car_id = ? AND detail = ?"
				+ " AND trip_id IS NOT NULL",
			new String[]{String.valueOf(carId), code});
		try
		{
			return cursor.moveToNext() ? cursor.getInt(0) : 0;
		}
		finally
		{
			cursor.close();
		}
	}

	private static final String META_CLEANUP_DAY = "cleanup_done_day";

	private long getMetaMs(String key)
	{
		String stored = getMeta(key);
		if (stored == null)
		{
			return 0L;
		}
		try
		{
			return Long.parseLong(stored);
		}
		catch (NumberFormatException e)
		{
			return 0L;
		}
	}

	/**
	 * keep raw readings for 90 days, then only per minute minimum, average and
	 * maximum. Trip totals, fault records and throttle events are kept forever.
	 */
	public synchronized void rollUpAndPrune()
	{
		// the limit is a whole minute, not the moment the cleanup happens to run:
		// the same readings fall on the same side of it however often it runs
		long threshold = ReadingRetention.cutoffMs(System.currentTimeMillis());
		SQLiteDatabase database = db();
		database.beginTransaction();
		try
		{
			// two statements, because "ON CONFLICT ... DO UPDATE" is newer than the
			// SQLite on Android 6: the insert fills what is missing, the update only
			// replaces a minute by one with at least as many samples.
			// The update goes first: a minute the insert is about to add has nothing
			// to update, so updating after it walked every row of the new table for
			// nothing. The result is the same either way.
			// one value for each place the limit is bound in the update
			Object[] bound = new Object[6];
			for (int i = 0; i < bound.length; i++)
			{
				bound[i] = Long.valueOf(threshold);
			}
			database.execSQL(YarisSchema.ROLLUP_UPDATE_SQL, bound);
			database.execSQL(YarisSchema.ROLLUP_INSERT_SQL,
				new Object[]{Long.valueOf(threshold)});
			// the raw readings around a mark are the ones he goes back to: two
			// minutes before a mark and two minutes after it are never rolled up
			database.execSQL(YarisSchema.PRUNE_SQL,
				new Object[]{Long.valueOf(threshold), TripMark.KIND_FAULT,
					TripMark.KIND_LAMP_AT_START, TripMark.KIND_MANUAL,
					Long.valueOf(ReadingRetention.MARK_WINDOW_MS)});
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
	/**
	 * His point 1 after b14: a trip whose car is not known yet is in the list whichever car
	 * is chosen, with the name "Car not known yet", so he can open it and answer the question
	 * or move it. It used to be in no list at all, because the list asked for the selected
	 * car only.
	 */
	static final String TRIP_LIST_WHERE = "closed = 1 AND (car_id = ? OR car_id = 0)";

	public synchronized List<TripRow> listTrips(int limit)
	{
		List<TripRow> result = new ArrayList<TripRow>();
		Cursor cursor = db().rawQuery(
			"SELECT id, started_ms, ended_ms, duration_ms, distance_km, fuel_l_est,"
				+ " avg_speed_kmh, max_speed_kmh, max_rpm, max_coolant_c, avg_l_100km,"
				+ " requests_per_s, protocol, close_reason, is_demo, n_total, car_id"
				+ " FROM " + YarisSchema.T_TRIP + " WHERE " + TRIP_LIST_WHERE
				+ " ORDER BY started_ms DESC LIMIT " + limit,
			new String[]{String.valueOf(selectedCarId())});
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
				long answers = cursor.isNull(15) ? 0L : cursor.getLong(15);
				// a trip stored before the average was kept holds the rate of its
				// last ten seconds: the answers of the whole trip and its duration
				// say the same thing, and they are what is shown
				row.requestsPerSecond = averageRate(answers, row.durationMs,
					row.requestsPerSecond);
				row.protocol = cursor.isNull(12) ? null : cleanProtocol(cursor.getString(12));
				row.closeReason = cursor.isNull(13) ? null : cursor.getString(13);
				row.demo = cursor.getInt(14) != 0;
				/* his point 3 after the push: the row carries its car, so the list can
				   say "Car not known yet" instead of leaving the question to the header */
				row.carId = cursor.isNull(16) ? 0L : cursor.getLong(16);
				row.carName = carName(row.carId);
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
	 * The average answers per second of a whole trip, never the rate of the last
	 * ten seconds, which made a quiet trip show 0.0.
	 *
	 * @param answers how many answers the trip holds
	 * @param durationMs how long it lasted
	 * @param fallback what to use when there is nothing to divide
	 * @return answers per second
	 */
	public static double averageRate(long answers, long durationMs, double fallback)
	{
		if (answers <= 0L || durationMs <= 0L)
		{
			return fallback;
		}
		return answers * 1000.0 / durationMs;
	}

	/**
	 * @param stored a protocol name as it was stored
	 * @return the name, or null when it was only the prompt of an older trip
	 */
	public static String cleanProtocol(String stored)
	{
		if (stored == null)
		{
			return null;
		}
		String text = stored.trim();
		if (com.fr3ts0n.ecu.prot.obd.ElmProt.isOnlyPrompt(text))
		{
			return null;
		}
		return text;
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
		values.put("car_id", Long.valueOf(selectedCarId()));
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
				+ " WHERE car_id = ? ORDER BY ts_ms DESC LIMIT " + limit,
			new String[]{String.valueOf(selectedCarId())});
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

	/** key of the trips whose car he has not said yet */
	public static final String META_CAR_QUESTION = "car_question";

	/** the last rate the adapter delivered, kept so it outlives a restart */
	public static final String META_LAST_RATE = RateMemo.KEY;

	@Override
	public long runningTripId()
	{
		return getTripId();
	}

	@Override
	public long carOfTrip(long tripId)
	{
		return carIdOfTrip(tripId);
	}

	@Override
	public CarQuestion openQuestions()
	{
		return openCarQuestions();
	}

	@Override
	public void saveQuestions(CarQuestion questions)
	{
		saveCarQuestions(questions);
	}

	@Override
	public void selectCar(long carId)
	{
		setSelectedCarId(carId);
	}

	/**
	 * @return the car questions which are still open, never null
	 */
	public synchronized CarQuestion openCarQuestions()
	{
		return CarQuestion.parse(getMeta(META_CAR_QUESTION));
	}

	/**
	 * @param questions the car questions which are still open
	 */
	public synchronized void saveCarQuestions(CarQuestion questions)
	{
		setMeta(META_CAR_QUESTION, questions == null ? "" : questions.format());
	}

	/**
	 * @param key meta key
	 * @return the stored value, or null
	 */
	/** @return the memo of the last rate, kept in this store's meta */
	private RateMemo rateMemo()
	{
		return new RateMemo(new RateMemo.Meta()
		{
			@Override
			public String get(String key)
			{
				return getMeta(key);
			}

			@Override
			public void set(String key, String value)
			{
				setMeta(key, value);
			}
		});
	}

	/**
	 * @param rate answers a second
	 * @param car the car the readings belong to
	 * @param atMs the moment
	 * @return true when it was written; a zero is never written
	 */
	public synchronized boolean saveLastRate(double rate, String car, long atMs)
	{
		return rateMemo().save(rate, car, atMs);
	}

	/** @return rate, car and moment of the last measurement, or null when none */
	public synchronized String[] getLastRate()
	{
		return rateMemo().read();
	}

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
		double closed = totals.getClosedThrottlePct();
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
			totals.restoreClosedThrottle(Double.parseDouble(stored));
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
				+ " WHERE full_tank = 1 AND car_id = ? ORDER BY ts_ms DESC LIMIT 2",
			new String[]{String.valueOf(selectedCarId())});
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
				+ " WHERE car_id = ? AND ts_ms >= ? AND ts_ms <= ?",
			new String[]{String.valueOf(selectedCarId()), String.valueOf(from),
				String.valueOf(to)});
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
				+ " WHERE car_id = ? AND closed = 1 AND started_ms > ? AND started_ms <= ?",
			new String[]{String.valueOf(selectedCarId()), String.valueOf(from),
				String.valueOf(to)});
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
		values.put("car_id", Long.valueOf(selectedCarId()));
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
				+ " WHERE car_id = ? AND applied_ms IS NOT NULL"
				+ " ORDER BY applied_ms DESC LIMIT 1",
			new String[]{String.valueOf(selectedCarId())});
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
