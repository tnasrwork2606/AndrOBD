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
import java.util.Vector;

/**
 * Receives every PID answer with the time it arrived, stores it, and feeds the
 * trip start and end rules.
 * <p>
 * Called on the protocol thread, so nothing here does disk work: readings go
 * into the store's buffer and are written by {@link #tick(long)} on the service
 * thread, at least every five seconds.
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

	private final TripStore store;
	private final TripLogic logic = new TripLogic();
	private final SampleMeter meter = new SampleMeter();
	private EndListener endListener;
	private long lastFlushMs;
	private String protocolName;
	private String adapterName;
	private boolean started;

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
	}

	/**
	 * one PID answer arrived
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
				double numeric = ((Number) value).doubleValue();
				store.addReading(timestampMs, pid, item.ofs, numeric);
				Object mnemonic = item.pv.get(EcuDataPv.FID_MNEMONIC);
				Object units = item.pv.get(EcuDataPv.FIELDS[EcuDataPv.FID_UNITS]);
				store.rememberPidItem(pid, item.ofs,
					mnemonic == null ? null : String.valueOf(mnemonic),
					units == null ? null : String.valueOf(units));
				if (pid == TripStore.PID_RPM)
				{
					logic.onRpm(numeric, timestampMs);
				}
			}
		}
	}

	/**
	 * called about once per second by the service
	 *
	 * @param now current time
	 */
	public void tick(long now)
	{
		logic.tick(now);
		store.setMeasuredRate(meter.perSecond(now));
		if (now - lastFlushMs >= FLUSH_INTERVAL_MS)
		{
			store.flush();
			lastFlushMs = now;
		}
	}

	/** report a change of the adapter connection */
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
