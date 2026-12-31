/*
 * Yaris Monitor - turns live PID data into stored readings
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import com.fr3ts0n.ecu.EcuDataItem;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Turns the PID answers into stored readings.
 * <p>
 * The protocol thread only reads the fresh values and puts them on a queue. All
 * the work that matters, the trip rules, the aggregates and every database
 * write, happens on the service thread in {@link #tick(long)}, so one thread
 * owns the trip logic and the disk is never touched from the protocol thread.
 */
public class TripRecorder implements ObdProt.PidDataListener, TripLogic.Listener
{
	private static final String TAG = "TripRecorder";

	/** how often buffered readings are written */
	public static final long FLUSH_INTERVAL_MS = 5000L;

	/** told when a trip closes on its own */
	public interface EndListener
	{
		void onTripClosed(long timestampMs, String reason);
	}

	/** one reading waiting to be stored */
	private static final class Sample
	{
		long ts;
		int pid;
		int ofs;
		double value;
	}

	/** one PID item seen for the first time */
	private static final class PidItem
	{
		int pid;
		int ofs;
		String mnemonic;
		String units;
	}

	private final TripStore store;
	private final TripLogic logic = new TripLogic();
	private final SampleMeter meter = new SampleMeter();

	/**
	 * The rate the last tick measured, where the Stall log can read it: the stall
	 * log opens its own store, so the value kept in the running trip's store was
	 * never the one it showed.
	 */
	private static volatile double measuredRate;

	/** when the last rate was written to the store, 0 for never */
	private long lastRateSavedAtMs;

	/** his G after b14: the car of the last rate, kept past the end of its trip */
	private final TripCarMemo lastRateCar = new TripCarMemo();

	/** @return answers a second the adapter delivered on the running trip, 0 when none */
	static double measuredRate()
	{
		return measuredRate;
	}

	/** @param rate answers a second, for the stall log */
	static void setMeasuredRate(double rate)
	{
		measuredRate = rate;
	}
	private final ConcurrentLinkedQueue<Sample> samples = new ConcurrentLinkedQueue<Sample>();
	/** moments to save, filled from the protocol thread and written on this one */
	private final ConcurrentLinkedQueue<TripMark> marks = new ConcurrentLinkedQueue<TripMark>();
	/** watches PID 01: the lamp and the number of codes */
	private final FaultMomentDetector faultDetector = new FaultMomentDetector();
	private final ConcurrentLinkedQueue<PidItem> newItems = new ConcurrentLinkedQueue<PidItem>();

	/**
	 * The database did not open. The readings still arrive and the pages still
	 * show them, but nothing is queued for a database which is not there.
	 */
	private volatile boolean databaseDown;
	private final Set<Long> knownItems = new HashSet<Long>();

	private EndListener endListener;
	private long lastFlushMs;
	/**
	 * what the screens read: written on the service thread, read anywhere. It is
	 * immutable, so a screen never takes the store lock and never waits for a
	 * database write.
	 */
	private volatile TripSnapshot published = TripSnapshot.EMPTY;
	private boolean connected;
	private String protocolName;
	private String adapterName;
	private boolean started;
	private boolean imperialUnits;

	public TripRecorder(Context context, boolean demo)
	{
		store = new TripStore(context, demo);
		logic.setListener(this);
	}

	public void setEndListener(EndListener listener)
	{
		endListener = listener;
	}

	public TripStore getStore()
	{
		return store;
	}

	public TripLogic getLogic()
	{
		return logic;
	}

	/**
	 * @param now current time
	 * @return the trip totals as the cockpit shows them
	 */
	public TripSnapshot snapshot(long now)
	{
		return store.snapshot(now, store.isDemo());
	}

	/**
	 * @return the last published snapshot, for the screens. It only reads a field.
	 */
	public TripSnapshot published()
	{
		return published;
	}

	/** build the snapshot on this thread and publish it for the screens */
	private void publish(long now)
	{
		TripSnapshot base = store.snapshot(now, store.isDemo());
		published = new TripSnapshot(base.distanceKm, base.fuelLitres, base.litresPer100Km,
			base.litresPerHour, logic.isRecording(), store.isDemo(), connected, base.fuelCut,
			TripService.isLiveDataStalled());
	}

	public SampleMeter getMeter()
	{
		return meter;
	}

	public boolean isRecording()
	{
		return logic.isRecording();
	}

	public boolean isDemo()
	{
		return store.isDemo();
	}

	public void setProtocolName(String name)
	{
		// the prompt is not a protocol name, and an empty one is no name at all
		protocolName = ElmProt.isOnlyPrompt(name) ? null : name.trim();
	}

	public void setAdapterName(String name)
	{
		adapterName = name;
	}

	/** attach to the protocol and open the database */
	public void start()
	{
		if (started)
		{
			return;
		}
		// the listener is attached before the database is opened: opening a full
		// database takes a moment, and every reading which arrives during it is
		// kept with the time it arrived at instead of being dropped
		ObdProt.setPidDataListener(this);
		try
		{
			store.open();
		}
		catch (TripStore.Unavailable failure)
		{
			// the database did not open: the listener stays, so the pages still get
			// their readings. Only the recording is off, and the page says why.
			databaseDown = true;
			Log.w(TAG, "the database did not open: " + failure.getMessage());
		}
		lastFlushMs = System.currentTimeMillis();
		started = true;
		Log.i(TAG, "recorder started, demo=" + store.isDemo());
	}

	/**
	 * @param rate answers a second
	 * @param now the moment
	 */
	private void saveLastRate(double rate, long now)
	{
		try
		{
			store.saveLastRate(rate, carName(), now);
			lastRateSavedAtMs = now;
		}
		catch (RuntimeException failure)
		{
			Log.w(TAG, "the rate could not be kept: " + failure.getMessage());
		}
	}

	/**
	 * @return the name of the car the readings belong to: the car of the running trip, or
	 *         the car of the trip which just ended, never the car which was chosen last
	 */
	private String carName()
	{
		try
		{
			long tripId = store.getTripId();
			long tripCarId = tripId > 0L ? store.carIdOfTrip(tripId) : 0L;
			lastRateCar.running(tripId, tripCarId);
			return store.carName(lastRateCar.carOf(tripId, tripCarId));
		}
		catch (RuntimeException failure)
		{
			return "";
		}
	}

	/** detach and close, saving whatever is left */
	public void stop()
	{
		if (!started)
		{
			return;
		}
		ObdProt.setPidDataListener(null);
		// the connection is ending: keep the rate of it for the stall log
		double rate = measuredRate();
		if (rate > 0.0 && !databaseDown)
		{
			saveLastRate(rate, System.currentTimeMillis());
		}
		if (logic.isRecording())
		{
			store.endTrip(System.currentTimeMillis(), TripLogic.REASON_STOPPED_BY_USER);
			logic.reset();
		}
		store.close();
		started = false;
		connected = false;
		published = TripSnapshot.EMPTY;
		LiveValues.clear();
		samples.clear();
		newItems.clear();
	}

	/**
	 * one PID answer arrived, called on the protocol thread: only read and queue
	 * <p>
	 * The data items are kept per service, so the lookup names the service, and
	 * only live data (01) becomes a trip reading: a freeze frame answer must
	 * never start or extend a trip.
	 *
	 * @param service the service which answered
	 * @param pid the PID that was answered
	 * @param timestampMs the time the answer arrived
	 */
	@Override
	public void onPidData(int service, int pid, long timestampMs)
	{
		if (service != ObdProt.OBD_SVC_DATA)
		{
			return;
		}
		meter.add(timestampMs);
		if (pid == PollPlanner.PID_LAMP)
		{
			// the lamp and the number of codes, read out of the answer itself
			TripMark mark = faultDetector.onReading(timestampMs,
				CommService.elm.isLampOn(), CommService.elm.getLampCodes());
			if (mark != null)
			{
				marks.add(mark);
			}
		}
		for (ReadingExtractor.Reading reading : ReadingExtractor.extract(service, pid, imperialUnits))
		{
			// the cockpit screens read from here; nothing is sent or requested.
			// the age is kept on the elapsed clock, which never goes back
			LiveValues.put(reading.pid, reading.metricValue, SystemClock.elapsedRealtime());
			if (databaseDown)
			{
				// nothing is queued for a database which is not there, so the queues
				// cannot grow while the page says why
				continue;
			}
			Sample sample = new Sample();
			sample.ts = timestampMs;
			sample.pid = reading.pid;
			sample.ofs = reading.ofs;
			sample.value = reading.metricValue;
			samples.add(sample);

			long key = (((long) reading.pid) << 8) | (reading.ofs & 0xFF);
			if (!knownItems.contains(Long.valueOf(key)))
			{
				knownItems.add(Long.valueOf(key));
				PidItem newItem = new PidItem();
				newItem.pid = reading.pid;
				newItem.ofs = reading.ofs;
				newItem.mnemonic = reading.mnemonic;
				newItem.units = reading.metricUnits;
				newItems.add(newItem);
			}
		}
	}

	/**
	 * Mark the moment now. The button and the notification call this from the
	 * screen thread; the row is written on the service thread at the next tick,
	 * which is at most a second away and never waits for the reading buffer.
	 *
	 * @param now the moment the driver tapped
	 */
	public void addManualMark(long now)
	{
		marks.add(TripMark.manual(now));
	}

	/** @return how many marks are waiting to be written */
	public int pendingMarks()
	{
		return marks.size();
	}

	/**
	 * called about once per second on the service thread
	 *
	 * @param now current time
	 */
	public void tick(long now)
	{
		imperialUnits = EcuDataItem.cnvSystem == EcuDataItem.SYSTEM_IMPERIAL;
		if (databaseDown)
		{
			// the pages and the notification still follow the readings, and no store
			// call is made which would throw
			publish(now);
			return;
		}
		writeMarks();
		writeNewPidItems();
		drainSamples();
		logic.tick(now);
		double rate = meter.perSecond(now);
		store.setMeasuredRate(rate);
		setMeasuredRate(rate);
		// the last value is kept for the stall log, at most once a minute and never
		// a zero, so it survives a restart of the app
		if (rate > 0.0 && RateMemo.due(now, lastRateSavedAtMs))
		{
			saveLastRate(rate, now);
		}
		if (now - lastFlushMs >= FLUSH_INTERVAL_MS)
		{
			store.flush();
			lastFlushMs = now;
		}
		publish(now);
	}

	/** write the moments which are waiting, on the service thread */
	private void writeMarks()
	{
		TripMark mark = marks.poll();
		while (mark != null)
		{
			store.addMark(mark);
			mark = marks.poll();
		}
	}

	private void writeNewPidItems()
	{
		PidItem item;
		while ((item = newItems.poll()) != null)
		{
			store.rememberPidItem(item.pid, item.ofs, item.mnemonic, item.units);
		}
	}

	private void drainSamples()
	{
		Sample sample;
		while ((sample = samples.poll()) != null)
		{
			logic.onReading(sample.ts);
			if (sample.pid == TripStore.PID_RPM)
			{
				// this may open a trip, so it runs before the reading is stored
				logic.onRpm(sample.value, sample.ts);
			}
			store.addReading(sample.ts, sample.pid, sample.ofs, sample.value);
		}
	}

	/**
	 * Another OBD service took the adapter, or gave it back. Called on the service
	 * thread; the trip is kept and the paused time is not counted.
	 *
	 * @param paused true while another service is being read
	 * @param timestampMs time of the change
	 */
	public void setPaused(boolean paused, long timestampMs)
	{
		logic.setPaused(paused, timestampMs);
	}

	/** report a change of the adapter connection, called on the service thread */
	public void onConnection(boolean connected, long timestampMs)
	{
		this.connected = connected;
		logic.onConnection(connected, timestampMs);
		if (connected)
		{
			store.noteConnected(timestampMs);
		}
		else
		{
			store.noteDisconnected(timestampMs);
			// nothing that was received before the drop may still look live
			LiveValues.clear();
		}
		publish(timestampMs);
	}

	/**
	 * End the running trip now: the car under the adapter is not this trip's car.
	 *
	 * @param timestampMs the moment
	 * @param reason why it ended
	 */
	public void endTripNow(long timestampMs, String reason)
	{
		if (logic.isRecording())
		{
			logic.endNow(timestampMs, reason);
		}
	}

	/** the car this trip belongs to, 0 while it is not known */
	private final TripCarState tripCar = new TripCarState();

	/**
	 * His A after b14: the trip is written under the car it was driven in, or under no car
	 * while that is not known, never under the car which was chosen last.
	 *
	 * @param carId the car of the trips which start from now on, 0 when not known
	 */
	public void setTripCarId(long carId)
	{
		tripCar.recognised(carId);
	}

	/**
	 * His point 3 after b14: a new connection starts under no car. The recorder is kept
	 * across connections, so the car of the connection before must not carry over.
	 */
	public void clearTripCar()
	{
		tripCar.onConnection();
	}

	@Override
	public void onTripStarted(long timestampMs)
	{
		// a new trip starts with an empty lamp history
		faultDetector.reset();
		store.startTrip(timestampMs, protocolName, adapterName, tripCar.current());
		Log.i(TAG, "trip started at " + timestampMs);
		publish(timestampMs);
	}

	@Override
	public void onTripEnded(long timestampMs, String reason)
	{
		store.endTrip(timestampMs, reason);
		publish(timestampMs);
		Log.i(TAG, "trip ended at " + timestampMs + ": " + reason);
		if (endListener != null)
		{
			endListener.onTripClosed(timestampMs, reason);
		}
	}
}
