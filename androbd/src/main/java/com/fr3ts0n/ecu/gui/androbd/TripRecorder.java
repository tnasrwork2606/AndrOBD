/*
 * Yaris Monitor - turns live PID data into stored readings
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.util.Log;

import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Vector;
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
	private final ConcurrentLinkedQueue<Sample> samples = new ConcurrentLinkedQueue<Sample>();
	private final ConcurrentLinkedQueue<PidItem> newItems = new ConcurrentLinkedQueue<PidItem>();
	private final Set<Long> knownItems = new HashSet<Long>();

	private EndListener endListener;
	private long lastFlushMs;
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
		protocolName = name;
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
		store.open();
		ObdProt.setPidDataListener(this);
		lastFlushMs = System.currentTimeMillis();
		started = true;
		Log.i(TAG, "recorder started, demo=" + store.isDemo());
	}

	/** detach and close, saving whatever is left */
	public void stop()
	{
		if (!started)
		{
			return;
		}
		ObdProt.setPidDataListener(null);
		if (logic.isRecording())
		{
			store.endTrip(System.currentTimeMillis(), TripLogic.REASON_STOPPED_BY_USER);
			logic.reset();
		}
		store.close();
		started = false;
		samples.clear();
		newItems.clear();
	}

	/**
	 * one PID answer arrived, called on the protocol thread: only read and queue
	 *
	 * @param pid the PID that was answered
	 * @param timestampMs the time the answer arrived
	 */
	@Override
	public void onPidData(int pid, long timestampMs)
	{
		meter.add(timestampMs);

		HashMap<Integer, Vector<EcuDataItem>> byOffset = ObdProt.dataItems.get(Integer.valueOf(pid));
		if (byOffset == null)
		{
			return;
		}
		for (Vector<EcuDataItem> items : byOffset.values())
		{
			for (EcuDataItem item : items)
			{
				if (item == null || item.pv == null)
				{
					continue;
				}
				Object value = item.pv.get(EcuDataPv.FIELDS[EcuDataPv.FID_VALUE]);
				if (!(value instanceof Number))
				{
					continue;
				}
				double shown = ((Number) value).doubleValue();
				Sample sample = new Sample();
				sample.ts = timestampMs;
				sample.pid = pid;
				sample.ofs = item.ofs;
				sample.value = UnitNormalizer.toMetric(pid, shown, imperialUnits);
				samples.add(sample);

				long key = (((long) pid) << 8) | (item.ofs & 0xFF);
				if (!knownItems.contains(Long.valueOf(key)))
				{
					knownItems.add(Long.valueOf(key));
					PidItem newItem = new PidItem();
					newItem.pid = pid;
					newItem.ofs = item.ofs;
					Object mnemonic = item.pv.get(EcuDataPv.FID_MNEMONIC);
					Object units = item.pv.get(EcuDataPv.FIELDS[EcuDataPv.FID_UNITS]);
					newItem.mnemonic = (mnemonic == null) ? null : String.valueOf(mnemonic);
					newItem.units = (units == null) ? null
						: UnitNormalizer.metricUnits(pid, String.valueOf(units), imperialUnits);
					newItems.add(newItem);
				}
			}
		}
	}

	/**
	 * called about once per second on the service thread
	 *
	 * @param now current time
	 */
	public void tick(long now)
	{
		imperialUnits = EcuDataItem.cnvSystem == EcuDataItem.SYSTEM_IMPERIAL;
		writeNewPidItems();
		drainSamples();
		logic.tick(now);
		store.setMeasuredRate(meter.perSecond(now));
		if (now - lastFlushMs >= FLUSH_INTERVAL_MS)
		{
			store.flush();
			lastFlushMs = now;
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
		logic.onConnection(connected, timestampMs);
		if (connected)
		{
			store.noteConnected(timestampMs);
		}
		else
		{
			store.noteDisconnected(timestampMs);
		}
	}

	@Override
	public void onTripStarted(long timestampMs)
	{
		store.startTrip(timestampMs, protocolName, adapterName);
		Log.i(TAG, "trip started at " + timestampMs);
	}

	@Override
	public void onTripEnded(long timestampMs, String reason)
	{
		store.endTrip(timestampMs, reason);
		Log.i(TAG, "trip ended at " + timestampMs + ": " + reason);
		if (endListener != null)
		{
			endListener.onTripClosed(timestampMs, reason);
		}
	}
}
