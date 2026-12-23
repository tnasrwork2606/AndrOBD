/*
 * Yaris Monitor - trips screen
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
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

		store = new TripStore(this, false);
	}

	@Override
	protected void onResume()
	{
		super.onResume();
		adapter.setFactor(store.getAppliedFactor());
		List<TripStore.TripRow> rows = store.listTrips(TRIP_LIMIT);
		adapter.setRows(rows);
		emptyView.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
	}

	@Override
	protected void onDestroy()
	{
		store.close();
		super.onDestroy();
	}
}
