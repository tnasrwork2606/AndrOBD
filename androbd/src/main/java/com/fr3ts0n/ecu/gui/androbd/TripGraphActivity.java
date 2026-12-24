/*
 * Yaris Monitor - the trip graph screen
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One trip, drawn as strips of readings on a shared time axis, with the moments
 * of the trip as lines and as a list.
 * <p>
 * The readings are loaded off the screen's thread, so a two hour trip opens
 * without freezing anything, and the graph only draws the window it is asked
 * for. Nothing here records anything: the screen reads the stored readings and
 * the stored moments, and a trip which is still being recorded is read only.
 */
public class TripGraphActivity extends AppCompatActivity
{
	/** the trip to show */
	public static final String EXTRA_TRIP_ID = "trip_id";
	public static final String EXTRA_START = "trip_start";
	public static final String EXTRA_END = "trip_end";
	public static final String EXTRA_DEMO = "trip_demo";

	/** how many variables may be drawn at once */
	public static final int MAX_VARIABLES = 6;
	/** how far before a mark the graph opens, and how far after it */
	public static final long MARK_BEFORE_MS = 60000L;
	public static final long MARK_AFTER_MS = 30000L;

	private static final String PREFS = "trip_graph";
	private static final String PREF_PICKED = "picked";
	private static final int REQUEST_CSV = 1001;

	private final GraphLabels labels = new GraphLabels();
	private final List<TripSeries.Variable> available = new ArrayList<TripSeries.Variable>();
	private final List<GraphPainter.Strip> strips = new ArrayList<GraphPainter.Strip>();
	private final List<TripMark> marks = new ArrayList<TripMark>();
	private final Handler ui = new Handler(Looper.getMainLooper());

	private TripGraphView graph;
	private LinearLayout marksList;
	private TextView marksTitle;
	private TextView emptyView;

	private TripStore store;
	private long tripId;
	private long tripStart;
	private long tripEnd;
	private boolean demo;
	private boolean perMinute;
	private boolean loading;

	/**
	 * @param context a context
	 * @param tripId the trip to open
	 * @param startedMs when the trip started
	 * @param endedMs when it ended, or the current time while it is recording
	 * @param demo true for a demo trip
	 * @return the intent which opens the graph
	 */
	public static Intent intentOf(Context context, long tripId, long startedMs, long endedMs,
	                              boolean demo)
	{
		Intent intent = new Intent(context, TripGraphActivity.class);
		intent.putExtra(EXTRA_TRIP_ID, tripId);
		intent.putExtra(EXTRA_START, startedMs);
		intent.putExtra(EXTRA_END, endedMs);
		intent.putExtra(EXTRA_DEMO, demo);
		return intent;
	}

	@Override
	protected void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);
		fillLabels();
		setContentView(R.layout.activity_trip_graph);
		setTitle(labels.title);

		tripId = getIntent().getLongExtra(EXTRA_TRIP_ID, -1L);
		tripStart = getIntent().getLongExtra(EXTRA_START, 0L);
		tripEnd = getIntent().getLongExtra(EXTRA_END, 0L);
		demo = getIntent().getBooleanExtra(EXTRA_DEMO, false);

		graph = findViewById(R.id.trip_graph);
		marksList = findViewById(R.id.graph_marks);
		marksTitle = findViewById(R.id.graph_marks_title);
		marksTitle.setText(labels.marks);
		graph.setListener(new TripGraphView.Listener()
		{
			@Override
			public void onWindowChanged(long fromMs, long toMs)
			{
				// the window is drawn by the view itself
			}

			@Override
			public void onTouchChanged(boolean hasTouch, long tsMs)
			{
				// the values panel reads the moment when it is opened
			}
		});

		findViewById(R.id.graph_all_values).setOnClickListener(new View.OnClickListener()
		{
			@Override
			public void onClick(View view)
			{
				showAllValues();
			}
		});
		findViewById(R.id.graph_whole_trip).setOnClickListener(new View.OnClickListener()
		{
			@Override
			public void onClick(View view)
			{
				showWholeTrip();
			}
		});
		findViewById(R.id.graph_variables).setOnClickListener(new View.OnClickListener()
		{
			@Override
			public void onClick(View view)
			{
				pickVariables();
			}
		});
		findViewById(R.id.graph_save_csv).setOnClickListener(new View.OnClickListener()
		{
			@Override
			public void onClick(View view)
			{
				askForCsvFile();
			}
		});

		load();
	}

	@Override
	protected void onDestroy()
	{
		if (store != null)
		{
			store.close();
			store = null;
		}
		super.onDestroy();
	}

	/** the words come from the resources, so the screen follows the phone language */
	private void fillLabels()
	{
		labels.title = getString(R.string.trip_graph_title);
		labels.graph = labels.title;
		labels.allValues = getString(R.string.graph_all_values);
		labels.wholeTrip = getString(R.string.graph_whole_trip);
		labels.variables = getString(R.string.graph_variables);
		labels.saveCsv = getString(R.string.graph_save_csv);
		labels.marks = getString(R.string.graph_marks);
		labels.noMarks = getString(R.string.graph_no_marks);
		labels.markMoment = getString(R.string.graph_mark_now);
		labels.lampAtStart = getString(R.string.graph_lamp_at_start);
		labels.seen = getString(R.string.graph_seen_later);
		labels.perMinute = getString(R.string.graph_per_minute);
		labels.note = getString(R.string.graph_note);
		labels.age = getString(R.string.graph_age);
		labels.at = getString(R.string.graph_at);
		labels.demo = getString(R.string.graph_demo);
		labels.nothing = getString(R.string.graph_nothing);
		labels.noData = getString(R.string.graph_no_data);
		labels.saved = getString(R.string.graph_saved);
		labels.saveFailed = getString(R.string.graph_save_failed);
		labels.lampOn = getString(R.string.graph_lamp_on);
		labels.codesUp = getString(R.string.graph_codes_up);
		labels.codesFormat = getString(R.string.graph_codes);
	}

	/** read the trip off the screen's thread */
	private void load()
	{
		if (loading || tripId <= 0L)
		{
			return;
		}
		loading = true;
		store = new TripStore(getApplicationContext(), demo);
		final long from = tripStart;
		final long to = (tripEnd > tripStart) ? tripEnd : System.currentTimeMillis();
		new Thread(new Runnable()
		{
			@Override
			public void run()
			{
				final List<TripSeries.Sample> samples = store.listReadings(tripId);
				final List<TripMark> tripMarks = store.listMarks(from, to);
				final List<TripStore.MinuteRow> minutes = samples.isEmpty()
					? store.listMinutes(tripId) : new ArrayList<TripStore.MinuteRow>();
				ui.post(new Runnable()
				{
					@Override
					public void run()
					{
						loaded(samples, tripMarks, minutes, from, to);
					}
				});
			}
		}, "trip-graph-load").start();
	}

	private void loaded(List<TripSeries.Sample> samples, List<TripMark> tripMarks,
	                    List<TripStore.MinuteRow> minutes, long from, long to)
	{
		loading = false;
		available.clear();
		perMinute = false;
		if (!samples.isEmpty())
		{
			available.addAll(TripSeries.build(samples, labels));
		}
		else if (!minutes.isEmpty())
		{
			// older than the raw readings: one row per minute, drawn as a band
			perMinute = true;
			available.addAll(buildMinutes(minutes));
		}
		marks.clear();
		marks.addAll(tripMarks);

		if (available.isEmpty())
		{
			Toast.makeText(this, labels.noData, Toast.LENGTH_LONG).show();
			finish();
			return;
		}
		// the calculated difference is a variable like any other, when both
		// throttle sensors are in this trip
		TripSeries.Variable throttle = find(ThrottleSensorDifference.PID_TP);
		TripSeries.Variable throttleB = find(ThrottleSensorDifference.PID_TP_B);
		if (throttle != null && throttleB != null)
		{
			TripSeries.Variable difference = ThrottleSensorDifference.series(throttle, throttleB);
			if (difference.size() > 0)
			{
				available.add(difference);
			}
		}

		graph.setTripStart(from);
		applySelection(pickedKeys());
		graph.setData(strips, marks, from, to, demo, perMinute);
		showMarks();
	}

	/** @return the per minute rows as variables the graph can draw */
	private List<TripSeries.Variable> buildMinutes(List<TripStore.MinuteRow> minutes)
	{
		List<TripSeries.Variable> variables = new ArrayList<TripSeries.Variable>();
		List<Integer> keys = new ArrayList<Integer>();
		for (TripStore.MinuteRow row : minutes)
		{
			int key = (row.pid << 8) | (row.ofs & 0xFF);
			if (!keys.contains(Integer.valueOf(key)))
			{
				keys.add(Integer.valueOf(key));
			}
		}
		for (Integer key : keys)
		{
			int pid = key.intValue() >> 8;
			int ofs = key.intValue() & 0xFF;
			List<TripSeries.Point> points = new ArrayList<TripSeries.Point>();
			for (TripStore.MinuteRow row : minutes)
			{
				if (row.pid == pid && row.ofs == ofs)
				{
					// the middle of the minute, with its smallest and largest value
					points.add(new TripSeries.Point(row.minuteMs + 30000L, row.avg));
				}
			}
			variables.add(TripSeries.variable(pid, ofs, labels.mnemonicOf(pid, ofs),
				labels.unitsOf(pid, ofs), points));
		}
		return variables;
	}

	private TripSeries.Variable find(int pid)
	{
		for (TripSeries.Variable variable : available)
		{
			if (variable.pid == pid && variable.ofs == 0)
			{
				return variable;
			}
		}
		return null;
	}

	/* ------------------------------------------------------------------ */
	/* the variables                                                      */
	/* ------------------------------------------------------------------ */

	private static String keyOf(TripSeries.Variable variable)
	{
		return variable.pid + ":" + variable.ofs;
	}

	private List<String> pickedKeys()
	{
		SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
		String stored = prefs.getString(PREF_PICKED, "");
		List<String> keys = new ArrayList<String>();
		if (stored != null && stored.length() > 0)
		{
			for (String part : stored.split(","))
			{
				if (part.length() > 0)
				{
					keys.add(part);
				}
			}
		}
		return keys;
	}

	private void rememberPicked(List<String> keys)
	{
		StringBuilder text = new StringBuilder();
		for (String key : keys)
		{
			if (text.length() > 0)
			{
				text.append(',');
			}
			text.append(key);
		}
		getSharedPreferences(PREFS, MODE_PRIVATE).edit()
			.putString(PREF_PICKED, text.toString()).apply();
	}

	/** draw the picked variables, or the default ones the first time */
	private void applySelection(List<String> keys)
	{
		strips.clear();
		for (String key : keys)
		{
			for (TripSeries.Variable variable : available)
			{
				if (keyOf(variable).equals(key) && !containsVariable(variable))
				{
					addStrip(variable);
					break;
				}
			}
		}
		if (strips.isEmpty())
		{
			// speed, engine speed, throttle, pedal, battery, and the difference
			int[] wanted = {0x0D, 0x0C, 0x11, 0x49, 0x42,
				ThrottleSensorDifference.SYNTHETIC_PID};
			for (int pid : wanted)
			{
				TripSeries.Variable variable = find(pid);
				if (variable != null && !containsVariable(variable)
					&& strips.size() < MAX_VARIABLES)
				{
					addStrip(variable);
				}
			}
		}
		if (strips.isEmpty())
		{
			// a trip which has none of those still shows what it has
			for (TripSeries.Variable variable : available)
			{
				if (strips.size() < MAX_VARIABLES)
				{
					addStrip(variable);
				}
			}
		}
		graph.setData(strips, marks, graph.getFromMs(), graph.getToMs(), demo, perMinute);
	}

	private boolean containsVariable(TripSeries.Variable variable)
	{
		for (GraphPainter.Strip strip : strips)
		{
			if (strip.variable.pid == variable.pid && strip.variable.ofs == variable.ofs)
			{
				return true;
			}
		}
		return false;
	}

	private void addStrip(TripSeries.Variable variable)
	{
		strips.add(new GraphPainter.Strip(variable,
			labels.mnemonicOf(variable.pid, variable.ofs),
			labels.unitsOf(variable.pid, variable.ofs), 0));
	}

	private void pickVariables()
	{
		final List<TripSeries.Variable> shown = new ArrayList<TripSeries.Variable>(available);
		String[] names = new String[shown.size()];
		final boolean[] picked = new boolean[shown.size()];
		for (int i = 0; i < shown.size(); i++)
		{
			TripSeries.Variable variable = shown.get(i);
			names[i] = labels.mnemonicOf(variable.pid, variable.ofs);
			picked[i] = containsVariable(variable);
		}
		new AlertDialog.Builder(this)
			.setTitle(String.format(Locale.US, getString(R.string.graph_pick_variables),
				Integer.valueOf(MAX_VARIABLES)))
			.setMultiChoiceItems(names, picked, new DialogInterface.OnMultiChoiceClickListener()
			{
				@Override
				public void onClick(DialogInterface dialog, int which, boolean checked)
				{
					picked[which] = checked;
					int count = 0;
					for (boolean one : picked)
					{
						if (one)
						{
							count++;
						}
					}
					if (count > MAX_VARIABLES)
					{
						picked[which] = false;
						((AlertDialog) dialog).getListView().setItemChecked(which, false);
						Toast.makeText(TripGraphActivity.this, R.string.graph_too_many,
							Toast.LENGTH_SHORT).show();
					}
				}
			})
			.setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener()
			{
				@Override
				public void onClick(DialogInterface dialog, int which)
				{
					List<String> keys = new ArrayList<String>();
					for (int i = 0; i < shown.size(); i++)
					{
						if (picked[i])
						{
							keys.add(keyOf(shown.get(i)));
						}
					}
					rememberPicked(keys);
					applySelection(keys);
				}
			})
			.setNegativeButton(android.R.string.cancel, null)
			.show();
	}

	/* ------------------------------------------------------------------ */
	/* the values at one moment                                           */
	/* ------------------------------------------------------------------ */

	private void showWholeTrip()
	{
		graph.setWindow(tripStart, (tripEnd > tripStart) ? tripEnd : System.currentTimeMillis());
	}

	private void showAllValues()
	{
		long moment = graph.hasTouch() ? graph.getTouchMs() : graph.getToMs();
		StringBuilder text = new StringBuilder();
		text.append(String.format(Locale.US, labels.at, GraphText.timeOfDay(moment)))
			.append('\n');
		for (TripSeries.Variable variable : available)
		{
			TripSeries.ValueAt value = variable.valueAt(moment);
			text.append('\n').append(labels.mnemonicOf(variable.pid, variable.ofs)).append(": ");
			if (value.shows())
			{
				text.append(GraphText.number(value.value));
				if (variable.units.length() > 0)
				{
					text.append(' ').append(variable.units);
				}
				text.append("  (")
					.append(String.format(Locale.US, labels.age, GraphText.seconds(value.ageMs)))
					.append(')');
			}
			else
			{
				text.append(labels.nothing);
			}
		}
		new AlertDialog.Builder(this)
			.setTitle(labels.allValues)
			.setMessage(text.toString())
			.setPositiveButton(android.R.string.ok, null)
			.show();
	}

	/* ------------------------------------------------------------------ */
	/* the moments                                                        */
	/* ------------------------------------------------------------------ */

	private void showMarks()
	{
		marksList.removeAllViews();
		if (marks.isEmpty())
		{
			TextView empty = new TextView(this);
			empty.setText(labels.noMarks);
			empty.setTextColor(GraphPainter.COLOR_DIM);
			marksList.addView(empty);
			return;
		}
		for (final TripMark mark : marks)
		{
			TextView row = new TextView(this);
			row.setText(String.format(Locale.US, "%s  %s",
				GraphText.timeOfDay(mark.tsMs), labels.describe(mark)));
			row.setTextColor(GraphPainter.COLOR_TEXT);
			row.setMinHeight((int) (48f * getResources().getDisplayMetrics().density));
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(8, 8, 8, 8);
			row.setOnClickListener(new View.OnClickListener()
			{
				@Override
				public void onClick(View view)
				{
					// sixty seconds before the moment and thirty after it
					graph.setWindow(mark.tsMs - MARK_BEFORE_MS, mark.tsMs + MARK_AFTER_MS);
					graph.setTouch(true, mark.tsMs);
					showAllValues();
				}
			});
			marksList.addView(row, new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		}
	}

	/* ------------------------------------------------------------------ */
	/* the file                                                           */
	/* ------------------------------------------------------------------ */

	private void askForCsvFile()
	{
		Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
		intent.addCategory(Intent.CATEGORY_OPENABLE);
		intent.setType("text/csv");
		intent.putExtra(Intent.EXTRA_TITLE, labels.csvName + "-" + tripId + ".csv");
		try
		{
			startActivityForResult(intent, REQUEST_CSV);
		}
		catch (RuntimeException ex)
		{
			// a phone without a file picker says so instead of crashing
			Toast.makeText(this, labels.saveFailed, Toast.LENGTH_LONG).show();
		}
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data)
	{
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode != REQUEST_CSV || resultCode != Activity.RESULT_OK || data == null)
		{
			return;
		}
		Uri uri = data.getData();
		if (uri == null)
		{
			return;
		}
		boolean saved = writeCsv(uri, graph.getFromMs(), graph.getToMs());
		Toast.makeText(this, saved ? labels.saved : labels.saveFailed, Toast.LENGTH_SHORT)
			.show();
	}

	/**
	 * @param uri where to write
	 * @param fromMs start of the visible window
	 * @param toMs end of the visible window
	 * @return true when the file was written
	 */
	private boolean writeCsv(Uri uri, long fromMs, long toMs)
	{
		OutputStream stream = null;
		Writer writer = null;
		try
		{
			stream = getContentResolver().openOutputStream(uri);
			if (stream == null)
			{
				return false;
			}
			writer = new OutputStreamWriter(stream, "UTF-8");
			writer.write("time_ms,variable,pid,value\n");
			for (GraphPainter.Strip strip : strips)
			{
				TripSeries.Variable variable = strip.variable;
				for (TripSeries.Point point : variable.points)
				{
					if (point.tsMs < fromMs || point.tsMs > toMs)
					{
						continue;
					}
					writer.write(String.format(Locale.US, "%d,%s,%d,%.4f\n",
						Long.valueOf(point.tsMs),
						labels.mnemonicOf(variable.pid, variable.ofs),
						Integer.valueOf(variable.pid), Double.valueOf(point.value)));
				}
			}
			writer.flush();
			return true;
		}
		catch (IOException ex)
		{
			return false;
		}
		finally
		{
			closeQuietly(writer);
			closeQuietly(stream);
		}
	}

	private static void closeQuietly(java.io.Closeable closeable)
	{
		if (closeable != null)
		{
			try
			{
				closeable.close();
			}
			catch (IOException ex)
			{
				// nothing to do about a file which will not close
			}
		}
	}
}
