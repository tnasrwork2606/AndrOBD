/*
 * Yaris Monitor - trips screen
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ListView;
import android.widget.TextView;

import java.util.List;

/**
 * The list of recorded trips, newest first.
 */
public class TripsActivity extends Activity
{
	private static final int TRIP_LIMIT = 200;

	private TripStore store;
	private boolean demo;
	private TripListAdapter adapter;
	private TextView emptyView;

	@Override
	protected void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_trips);
		setTitle(R.string.yaris_trips);

		ListView list = (ListView) findViewById(R.id.trip_list);
		emptyView = (TextView) findViewById(R.id.trip_empty);
		adapter = new TripListAdapter(this);
		list.setAdapter(adapter);
		list.setEmptyView(emptyView);
		// a trip opens its graph: the readings, the moments and the values
		list.setOnItemClickListener(new AdapterView.OnItemClickListener()
		{
			@Override
			public void onItemClick(AdapterView<?> parent, View view, int position, long id)
			{
				TripStore.TripRow row = (TripStore.TripRow) adapter.getItem(position);
				if (row == null)
				{
					return;
				}
				long end = (row.recording || row.endedMs <= 0L)
					? System.currentTimeMillis() : row.endedMs;
				startActivity(TripGraphActivity.intentOf(TripsActivity.this, row.id,
					row.startedMs, end, demo));
			}
		});

		// demo and real trips live in two databases: never show one in the other
		demo = StoreChoice.useDemoStore(TripService.isRunning(),
			TripService.isDemoRecording(),
			CommService.medium == CommService.MEDIUM.DEMO);
		store = new TripStore(this, demo);
		setTitle(demo ? getString(R.string.yaris_trips_demo) : getString(R.string.yaris_trips));
		// the label is part of the layout, so the demo database is visible at once
		TextView header = (TextView) findViewById(R.id.trip_header);
		if (header != null)
		{
			header.setText(demo ? R.string.yaris_trips_demo : R.string.yaris_trips);
		}
		ScreenChrome.applyStatusBar(this);
	}

	@Override
	protected void onResume()
	{
		super.onResume();
		adapter.setFactor(store.getAppliedFactor());
		// only a running recorder is "recording now": a trip left open by a crash is
		// closed here instead of being shown as if it were still running
		TripStore.TripRow open = null;
		if (TripService.isRecording())
		{
			open = store.getOpenTrip();
		}
		else
		{
			store.closeInterruptedTrips();
		}
		adapter.setRecording(open);
		List<TripStore.TripRow> rows = store.listTrips(TRIP_LIMIT);
		adapter.setRows(rows);
		emptyView.setVisibility((rows.isEmpty() && open == null) ? View.VISIBLE : View.GONE);
	}

	@Override
	protected void onDestroy()
	{
		store.close();
		super.onDestroy();
	}
}
