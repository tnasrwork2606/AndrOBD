/*
 * Yaris Monitor - trips list adapter
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Shows one recorded trip per row: date, duration, distance, speeds, RPM,
 * coolant, estimated fuel and average consumption. A value that was never
 * received is shown as No data, never as zero.
 */
public class TripListAdapter extends BaseAdapter
{
	private final Context context;
	private final List<TripStore.TripRow> rows = new ArrayList<TripStore.TripRow>();
	private final DateFormat dateFormat;
	/** correction factor the user confirmed, 1.0 when there is none */
	private double factor = 1.0;
	/** the trip that is being recorded right now, shown first */
	private TripStore.TripRow recording;

	public TripListAdapter(Context context)
	{
		this.context = context;
		this.dateFormat = android.text.format.DateFormat.getMediumDateFormat(context);
	}

	/**
	 * @param open the trip being recorded right now, shown as the first row;
	 *             null when nothing is recording
	 */
	public void setRecording(TripStore.TripRow open)
	{
		recording = open;
		notifyDataSetChanged();
	}

	public void setRows(List<TripStore.TripRow> newRows)
	{
		rows.clear();
		if (newRows != null)
		{
			rows.addAll(newRows);
		}
		notifyDataSetChanged();
	}

	/**
	 * @param confirmedFactor factor the user confirmed, applied to the estimate
	 *                        on screen only; the stored estimate never changes
	 */
	public void setFactor(double confirmedFactor)
	{
		factor = (confirmedFactor > 0.0) ? confirmedFactor : 1.0;
		notifyDataSetChanged();
	}

	@Override
	public int getCount()
	{
		return rows.size() + (recording != null ? 1 : 0);
	}

	@Override
	public Object getItem(int position)
	{
		if (recording != null)
		{
			if (position == 0)
			{
				return recording;
			}
			return rows.get(position - 1);
		}
		return rows.get(position);
	}

	@Override
	public long getItemId(int position)
	{
		return ((TripStore.TripRow) getItem(position)).id;
	}

	@Override
	public View getView(int position, View convertView, ViewGroup parent)
	{
		View view = convertView;
		if (view == null)
		{
			view = LayoutInflater.from(context).inflate(R.layout.row_trip, parent, false);
		}
		TripStore.TripRow row = (TripStore.TripRow) getItem(position);

		if (row.recording)
		{
			// the running trip: no end time yet, so no duration and no averages
			setText(view, R.id.trip_date, context.getString(R.string.yaris_recording_now) + "  "
				+ android.text.format.DateFormat.format("HH:mm", row.startedMs));
			setText(view, R.id.trip_duration, "");
			setText(view, R.id.trip_distance, context.getString(R.string.yaris_distance) + ": "
				+ format(row.distanceKm, "%.1f", " km"));
			setText(view, R.id.trip_speed, "");
			setText(view, R.id.trip_rpm, context.getString(R.string.yaris_max_rpm) + ": "
				+ format(row.maxRpm, "%.0f", " rpm"));
			setText(view, R.id.trip_coolant, "");
			setText(view, R.id.trip_fuel, context.getString(R.string.yaris_fuel_est) + ": "
				+ format(row.fuelLitres, "%.2f", " L"));
			setText(view, R.id.trip_consumption, "");
			setText(view, R.id.trip_detail, context.getString(R.string.yaris_recording_now));
			return view;
		}

		setText(view, R.id.trip_date, dateFormat.format(new Date(row.startedMs)) + "  "
			+ android.text.format.DateFormat.format("HH:mm", row.startedMs));

		setText(view, R.id.trip_duration, context.getString(R.string.yaris_duration) + ": "
			+ formatDuration(row.durationMs));
		setText(view, R.id.trip_distance, context.getString(R.string.yaris_distance) + ": "
			+ format(row.distanceKm, "%.1f", " km"));
		setText(view, R.id.trip_speed, context.getString(R.string.yaris_speed) + ": "
			+ format(row.avgSpeedKmh, "%.0f", " km/h")
			+ " / " + format(row.maxSpeedKmh, "%.0f", " km/h"));
		setText(view, R.id.trip_rpm, context.getString(R.string.yaris_max_rpm) + ": "
			+ format(row.maxRpm, "%.0f", " rpm"));
		setText(view, R.id.trip_coolant, context.getString(R.string.yaris_max_coolant) + ": "
			+ format(row.maxCoolantC, "%.0f", " C"));
		setText(view, R.id.trip_fuel, context.getString(R.string.yaris_fuel_est) + ": "
			+ format(row.fuelLitres, "%.2f", " L") + corrected(row.fuelLitres, "%.2f", " L"));
		setText(view, R.id.trip_consumption, context.getString(R.string.yaris_consumption) + ": "
			+ format(row.avgLitresPer100Km, "%.1f", " L/100km")
			+ corrected(row.avgLitresPer100Km, "%.1f", " L/100km"));

		StringBuilder detail = new StringBuilder();
		/* his point 3 after the push: the row says which car the trip belongs to, and a
		   trip whose car is not known yet says so in the row itself */
		detail.append(rowCarText(row.carName)).append(" | ");
		detail.append(context.getString(R.string.yaris_estimated));
		if (row.protocol != null && row.protocol.length() > 0)
		{
			detail.append(" | ").append(row.protocol);
		}
		if (!Double.isNaN(row.requestsPerSecond))
		{
			detail.append(String.format(Locale.getDefault(), " | %.1f/s", Double.valueOf(row.requestsPerSecond)));
		}
		setText(view, R.id.trip_detail, detail.toString());
		return view;
	}

	/**
	 * His point 3 after the push: the text a row shows for its car. A trip whose car is
	 * not known yet says "Car not known yet" in the row, never the name of the car which
	 * happens to be chosen.
	 *
	 * @param carName the name the store found for the trip's car, null when there is none
	 * @return the text of the row's car
	 */
	static String rowCarText(String carName)
	{
		if (carName == null || carName.trim().isEmpty())
		{
			return TripStore.CAR_NOT_KNOWN;
		}
		return carName;
	}

	private void setText(View root, int id, String text)
	{
		TextView view = (TextView) root.findViewById(id);
		if (view != null)
		{
			view.setText(text);
		}
	}

	private String format(double value, String pattern, String unit)
	{
		if (Double.isNaN(value))
		{
			return context.getString(R.string.yaris_no_data);
		}
		return String.format(Locale.getDefault(), pattern, Double.valueOf(value)) + unit;
	}

	/** the confirmed correction, shown next to the estimate and never instead of it */
	private String corrected(double value, String pattern, String unit)
	{
		if (Math.abs(factor - 1.0) < 0.0001 || Double.isNaN(value))
		{
			return "";
		}
		return " (" + context.getString(R.string.yaris_corrected) + " "
			+ String.format(Locale.getDefault(), pattern, Double.valueOf(value * factor)) + unit + ")";
	}

	private String formatDuration(long durationMs)
	{
		return TripFormat.duration(durationMs);
	}
}
