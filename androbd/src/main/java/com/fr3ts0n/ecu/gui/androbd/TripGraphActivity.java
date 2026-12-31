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
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One trip, drawn as strips of readings on a shared time axis, with the moments
 * of the trip as lines and as a list.
 * <p>
 * Everything that costs time happens on the loading thread: reading the
 * readings, building the variables, pairing the two throttle sensors, and
 * writing the CSV. The screen only draws what it is given, so a two hour trip
 * never freezes it and a trip which is still being recorded is read only.
 * <p>
 * A trip recorded before PID 01 was read has no lamp marks, and an old trip may
 * only have one row per minute left: both open here, the raw readings where they
 * exist and the per minute rows everywhere else.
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
	private final Map<Integer, String> names = new HashMap<Integer, String>();
	private final Map<Integer, String> units = new HashMap<Integer, String>();
	private final List<TripSeries.Variable> available = new ArrayList<TripSeries.Variable>();
	private final List<GraphPainter.Strip> strips = new ArrayList<GraphPainter.Strip>();
	private final List<TripMark> marks = new ArrayList<TripMark>();
	private final Handler ui = new Handler(Looper.getMainLooper());

	private TripGraphView graph;
	private LinearLayout marksList;
	private TextView marksTitle;
	private TextView seenLater;

	private TripStore store;
	private long tripId;
	private long tripStart;
	private long tripEnd;
	private boolean demo;
	private boolean perMinute;
	private volatile boolean loading;
	private volatile boolean destroyed;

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
		// the clock and the icons follow the theme, as on the other screens
		ScreenChrome.applyStatusBar(this);
		fillLabels();
		fillNames();
		setContentView(R.layout.activity_trip_graph);
		setTitle(labels.title);


		tripId = getIntent().getLongExtra(EXTRA_TRIP_ID, -1L);
		tripStart = getIntent().getLongExtra(EXTRA_START, 0L);
		tripEnd = getIntent().getLongExtra(EXTRA_END, 0L);
		demo = getIntent().getBooleanExtra(EXTRA_DEMO, false);

		graph = findViewById(R.id.trip_graph);
		marksList = findViewById(R.id.graph_marks);
		marksTitle = findViewById(R.id.graph_marks_title);
		seenLater = findViewById(R.id.graph_seen_later);
		marksTitle.setText(labels.marks);
		seenLater.setText(labels.seen);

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
		destroyed = true;
		if (!loading && store != null)
		{
			// the loading thread closes the store itself when it is still running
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
		// one code and twelve codes each read correctly, in both languages
		labels.pluralCodes = new GraphLabels.Codes()
		{
			@Override
			public String forCount(int numCodes)
			{
				return getResources().getQuantityString(R.plurals.graph_codes, numCodes,
					Integer.valueOf(numCodes));
			}
		};
		labels.addNote = getString(R.string.graph_add_note);
		labels.noteHint = getString(R.string.graph_note_hint);
		labels.noteSaved = getString(R.string.graph_note_saved);
	}

	/** the variable names and units, from the resources, in the phone's language */
	private void fillNames()
	{
		int[][] map = {{0x01, R.string.graph_var_01}, {0x04, R.string.graph_var_04},
			{0x05, R.string.graph_var_05}, {0x06, R.string.graph_var_06},
			{0x07, R.string.graph_var_07}, {0x0C, R.string.graph_var_0c},
			{0x0D, R.string.graph_var_0d}, {0x0E, R.string.graph_var_0e},
			{0x0F, R.string.graph_var_0f}, {0x10, R.string.graph_var_10},
			{0x11, R.string.graph_var_11}, {0x14, R.string.graph_var_14},
			{0x15, R.string.graph_var_15}, {0x42, R.string.graph_var_42},
			{0x45, R.string.graph_var_45}, {0x47, R.string.graph_var_47},
			{0x49, R.string.graph_var_49}, {0x4A, R.string.graph_var_4a},
			{0x4C, R.string.graph_var_4c},
			{ThrottleSensorDifference.SYNTHETIC_PID, R.string.graph_var_dtp}};
		for (int[] entry : map)
		{
			names.put(Integer.valueOf(entry[0]), getString(entry[1]));
		}
		String percent = getString(R.string.graph_unit_pct);
		String celsius = getString(R.string.cockpit_celsius);
		String rpm = getString(R.string.cockpit_rpm);
		String kmh = getString(R.string.cockpit_kmh);
		String deg = getString(R.string.graph_unit_deg);
		String gps = getString(R.string.graph_unit_gps);
		String volt = getString(R.string.cockpit_volt);
		int[][] unitMap = {{0x01, 0}, {0x04, R.string.graph_unit_pct}, {0x05, R.string.cockpit_celsius},
			{0x06, R.string.graph_unit_pct}, {0x07, R.string.graph_unit_pct},
			{0x0C, R.string.cockpit_rpm}, {0x0D, R.string.cockpit_kmh},
			{0x0E, R.string.graph_unit_deg}, {0x0F, R.string.cockpit_celsius},
			{0x10, R.string.graph_unit_gps}, {0x11, R.string.graph_unit_pct},
			{0x14, 0}, {0x15, 0}, {0x42, R.string.cockpit_volt},
			{0x45, R.string.graph_unit_pct}, {0x47, R.string.graph_unit_pct},
			{0x49, R.string.graph_unit_pct}, {0x4A, R.string.graph_unit_pct},
			{0x4C, R.string.graph_unit_pct},
			{ThrottleSensorDifference.SYNTHETIC_PID, R.string.cockpit_volt}};
		for (int[] entry : unitMap)
		{
			units.put(Integer.valueOf(entry[0]),
				entry[1] == 0 ? "" : getString(entry[1]));
		}
		// the strings above are read once, so a missing resource is a build error
		if (percent.length() == 0 || celsius.length() == 0 || rpm.length() == 0
			|| kmh.length() == 0 || deg.length() == 0 || gps.length() == 0
			|| volt.length() == 0)
		{
			units.clear();
		}
	}

	/**
	 * His point 2: the window wrote "PID 1F" where the PID table has a name, so the
	 * table fills in whatever the app's own names leave out, and PID 01 takes the
	 * table's two rows ("Lamp: on/off", "Stored codes: n").
	 */
	private String nameOf(int pid, int ofs)
	{
		return GraphNames.nameOf(pid, ofs, names);
	}

	/** the name of a variable the graph holds by PID alone */
	private String nameOf(int pid)
	{
		return nameOf(pid, 0);
	}

	private String unitsOf(int pid, int ofs)
	{
		String unit = units.get(Integer.valueOf(pid));
		if (unit != null && unit.length() > 0)
		{
			return unit;
		}
		return GraphNames.unitsOf(pid, ofs);
	}

	/** the unit of a variable the graph holds by PID alone */
	private String unitsOf(int pid)
	{
		return unitsOf(pid, 0);
	}

	/** the names the graph and the series use */
	private final TripSeries.PidNames pidNames = new TripSeries.PidNames()
	{
		@Override
		public String mnemonicOf(int pid, int ofs)
		{
			return nameOf(pid, ofs);
		}

		@Override
		public String unitsOf(int pid, int ofs)
		{
			return TripGraphActivity.this.unitsOf(pid, ofs);
		}
	};

	/**
	 * Read the trip off the screen's thread: the readings, the per minute rows
	 * and the marks, then build the variables and pair the throttle sensors here,
	 * never on the screen.
	 */
	private void load()
	{
		if (loading || tripId <= 0L)
		{
			return;
		}
		loading = true;
		store = new TripStore(getApplicationContext(), demo);
		// the car the trip belongs to, in the title, so a BMW trip never reads as
		// a Yaris one
		try
		{
			setTitle(labels.title + " \u00b7 " + store.carName(store.carIdOfTrip(tripId)));
		}
		catch (TripStore.Unavailable failure)
		{
			UiNotice.show(this);
		}
		final long from = tripStart;
		final long to = (tripEnd > tripStart) ? tripEnd : System.currentTimeMillis();
		new Thread(new Runnable()
		{
			@Override
			public void run()
			{
				List<TripSeries.Variable> built = new ArrayList<TripSeries.Variable>();
				List<TripMark> tripMarks = new ArrayList<TripMark>();
				boolean minutes = false;
				try
				{
					List<TripSeries.Sample> samples = store.listReadings(tripId);
					List<TripStore.MinuteRow> rows = store.listMinutes(tripId);
					tripMarks = store.listMarksOfTrip(tripId, from, to);
					// a trip older than the raw readings: the minutes carry the rest,
					// for the variables which lost all of it and for the part of a
					// variable which only kept the readings around a moment
					built.addAll(TripMinutes.merge(rows, TripSeries.build(samples, pidNames),
						minuteNames));
					for (TripSeries.Variable variable : built)
					{
						minutes = minutes || variable.isPerMinute();
					}
					// the calculated difference, built here and not on the screen: it
					// belongs to the Yaris, and on another car its two readings mean
					// nothing together
					TripSeries.Variable throttle = find(built, ThrottleSensorDifference.PID_TP);
					TripSeries.Variable throttleB = find(built, ThrottleSensorDifference.PID_TP_B);
					if (throttle != null && throttleB != null && showsThrottleDifference())
					{
						TripSeries.Variable difference =
							ThrottleSensorDifference.series(throttle, throttleB);
						if (difference.size() > 0)
						{
							built.add(difference);
						}
					}
				}
				catch (TripStore.Unavailable failure)
				{
					// the database did not open: the page says so instead of staying empty
					runOnUiThread(new Runnable()
					{
						@Override
						public void run()
						{
							UiNotice.show(TripGraphActivity.this);
						}
					});
				}
				catch (RuntimeException ex)
				{
					// a trip which cannot be read says so instead of crashing
					built.clear();
				}
				if (destroyed)
				{
					closeStore();
					return;
				}
				final List<TripSeries.Variable> variables = built;
				final List<TripMark> loadedMarks = tripMarks;
				final boolean perMinuteLoaded = minutes;
				ui.post(new Runnable()
				{
					@Override
					public void run()
					{
						loaded(variables, loadedMarks, perMinuteLoaded, from, to);
					}
				});
			}
		}, "trip-graph-load").start();
	}

	private void closeStore()
	{
		TripStore current = store;
		store = null;
		if (current != null)
		{
			current.close();
		}
	}

	private void loaded(List<TripSeries.Variable> variables, List<TripMark> tripMarks,
	                    boolean perMinuteLoaded, long from, long to)
	{
		loading = false;
		available.clear();
		available.addAll(variables);
		perMinute = perMinuteLoaded;
		marks.clear();
		marks.addAll(tripMarks);

		if (available.isEmpty())
		{
			Toast.makeText(this, labels.noData, Toast.LENGTH_LONG).show();
			finish();
			return;
		}
		graph.setTripStart(from);
		graph.setEstimatedText(getString(R.string.graph_estimated));
		graph.setPerMinuteText(perMinute ? labels.perMinute : "");
		applySelection(pickedKeys());
		// the whole trip is what the graph may be zoomed within, whatever the variables
		graph.setTripLimits(from, to);
		graph.setData(strips, marks, from, to, demo, perMinute);
		showMarks();
	}

	/**
	 * The per minute rows of the variables which have no raw readings left, so an
	 * old trip keeps its whole graph instead of only the part around a mark.
	 *
	 * @param rows the rolled up rows of the trip
	 * @param raw the variables which still have raw readings
	 * @return one banded variable per PID which has only minutes
	 */
	private final TripMinutes.Names minuteNames = new TripMinutes.Names()
	{
		@Override
		public String nameOf(int pid)
		{
			return TripGraphActivity.this.nameOf(pid);
		}

		@Override
		public String unitsOf(int pid)
		{
			return TripGraphActivity.this.unitsOf(pid);
		}
	};

	private static TripSeries.Variable find(List<TripSeries.Variable> variables, int pid)
	{
		for (TripSeries.Variable variable : variables)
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
				TripSeries.Variable variable = find(available, pid);
				if (variable != null && !containsVariable(variable)
					&& strips.size() < MAX_VARIABLES)
				{
					addStrip(variable);
				}
			}
		}
		if (strips.isEmpty())
		{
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
		strips.add(new GraphPainter.Strip(variable, nameOf(variable.pid, variable.ofs),
			unitsOf(variable.pid, variable.ofs), 0));
	}

	private void pickVariables()
	{
		final List<TripSeries.Variable> shown = new ArrayList<TripSeries.Variable>(available);
		String[] items = new String[shown.size()];
		final boolean[] picked = new boolean[shown.size()];
		for (int i = 0; i < shown.size(); i++)
		{
			TripSeries.Variable variable = shown.get(i);
			items[i] = nameOf(variable.pid, variable.ofs);
			picked[i] = containsVariable(variable);
		}
		new AlertDialog.Builder(this)
			.setTitle(String.format(Locale.US, getString(R.string.graph_pick_variables),
				Integer.valueOf(MAX_VARIABLES)))
			.setMultiChoiceItems(items, picked, new DialogInterface.OnMultiChoiceClickListener()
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
			text.append('\n').append(nameOf(variable.pid, variable.ofs)).append(": ");
			if (value.shows())
			{
				text.append(GraphText.number(value.value));
				String unit = unitsOf(variable.pid, variable.ofs);
				if (unit.length() > 0)
				{
					text.append(' ').append(unit);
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
			String line = String.format(Locale.US, "%s  %s",
				GraphText.timeOfDay(mark.tsMs), labels.describe(mark));
			if (mark.note.length() > 0 && !TripMark.KIND_MANUAL.equals(mark.kind))
			{
				line = line + "  -  " + mark.note;
			}
			row.setText(line);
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
			row.setOnLongClickListener(new View.OnLongClickListener()
			{
				@Override
				public boolean onLongClick(View view)
				{
					askForNote(mark);
					return true;
				}
			});
			marksList.addView(row, new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		}
	}

	/** a note added later, stored in the same row of the same moment */
	private void askForNote(final TripMark mark)
	{
		final EditText input = new EditText(this);
		input.setText(mark.note);
		input.setHint(labels.noteHint);
		new AlertDialog.Builder(this)
			.setTitle(labels.addNote)
			.setView(input)
			.setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener()
			{
				@Override
				public void onClick(DialogInterface dialog, int which)
				{
					saveNote(mark, input.getText().toString());
				}
			})
			.setNegativeButton(android.R.string.cancel, null)
			.show();
	}

	private void saveNote(final TripMark mark, final String note)
	{
		new Thread(new Runnable()
		{
			@Override
			public void run()
			{
				TripStore noteStore = new TripStore(getApplicationContext(), demo);
				try
				{
					noteStore.updateMarkNote(mark.tsMs, mark.kind, mark.withNote(note));
				}
				finally
				{
					noteStore.close();
				}
				ui.post(new Runnable()
				{
					@Override
					public void run()
					{
						int index = marks.indexOf(mark);
						if (index >= 0)
						{
							marks.set(index, mark.withNote(note));
						}
						showMarks();
						Toast.makeText(TripGraphActivity.this, labels.noteSaved,
							Toast.LENGTH_SHORT).show();
					}
				});
			}
		}, "trip-graph-note").start();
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
		final Uri uri = data.getData();
		if (uri == null)
		{
			return;
		}
		final long from = graph.getFromMs();
		final long to = graph.getToMs();
		final List<GraphPainter.Strip> exported = new ArrayList<GraphPainter.Strip>(strips);
		// the file is written off the screen's thread
		new Thread(new Runnable()
		{
			@Override
			public void run()
			{
				final boolean saved = writeCsv(uri, from, to, exported);
				ui.post(new Runnable()
				{
					@Override
					public void run()
					{
						Toast.makeText(TripGraphActivity.this,
							saved ? labels.saved : labels.saveFailed, Toast.LENGTH_SHORT).show();
					}
				});
			}
		}, "trip-graph-csv").start();
	}

	/**
	 * @param uri where to write
	 * @param fromMs start of the visible window
	 * @param toMs end of the visible window
	 * @param exported the strips on the screen
	 * @return true when the file was written
	 */
	private boolean writeCsv(Uri uri, long fromMs, long toMs, List<GraphPainter.Strip> exported)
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
			// the byte order mark makes Excel read the Arabic as UTF-8
			writer.write('\uFEFF');
			writer.write("time_ms,local_time,variable,pid,value\n");
			for (GraphPainter.Strip strip : exported)
			{
				TripSeries.Variable variable = strip.variable;
				for (TripSeries.Point point : variable.points)
				{
					if (point.tsMs < fromMs || point.tsMs > toMs)
					{
						continue;
					}
					writer.write(String.format(Locale.US, "%d,%s,%s,%d,%.4f\n",
						Long.valueOf(point.tsMs), GraphText.timeOfDay(point.tsMs),
						nameOf(variable.pid, variable.ofs), Integer.valueOf(variable.pid),
						Double.valueOf(point.value)));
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

	/** @return true when the throttle sensor difference belongs to this trip's car */
	private boolean showsThrottleDifference()
	{
		if (store == null)
		{
			return false;
		}
		try
		{
			return CarProfile.hasThrottleSensorDifference(store.carIdOfTrip(tripId));
		}
		catch (TripStore.Unavailable failure)
		{
			// no car, no difference: the page already says why the data is missing
			return false;
		}
	}
}
