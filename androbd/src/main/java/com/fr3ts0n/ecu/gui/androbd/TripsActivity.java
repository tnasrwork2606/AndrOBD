/*
 * Yaris Monitor - trips screen
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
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
		// a long touch asks which car the trip belongs to
		list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener()
		{
			@Override
			public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id)
			{
				TripStore.TripRow row = (TripStore.TripRow) adapter.getItem(position);
				if (row != null)
				{
					askWhichCar(row.id);
				}
				return true;
			}
		});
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
		android.view.View cars = findViewById(R.id.trips_cars);
		if (cars != null)
		{
			cars.setOnClickListener(new View.OnClickListener()
			{
				@Override
				public void onClick(View view)
				{
					startActivity(new android.content.Intent(TripsActivity.this,
						CarsActivity.class));
				}
			});
		}
		ScreenChrome.applyStatusBar(this);
	}

	@Override
	public boolean onCreateOptionsMenu(android.view.Menu menu)
	{
		menu.add(0, 1, 0, R.string.yaris_cars);
		return true;
	}

	@Override
	public boolean onOptionsItemSelected(android.view.MenuItem item)
	{
		if (item.getItemId() == 1)
		{
			startActivity(new android.content.Intent(this, CarsActivity.class));
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	@Override
	protected void onResume()
	{
		super.onResume();
		try
		{
			loadTrips();
		}
		catch (TripStore.Unavailable failure)
		{
			// the old data is kept; the page says so and stays open
			UiNotice.show(this);
		}
	}

	private void loadTrips()
	{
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
		showCarName();
		askCarIfPending();
		emptyView.setVisibility((rows.isEmpty() && open == null) ? View.VISIBLE : View.GONE);
	}

	@Override
	protected void onPause()
	{
		// a rotation or another screen: the question belongs to this page, not to the
		// one which comes after it
		CarQuestionDialog.dismissFor(this);
		super.onPause();
	}

	@Override
	protected void onDestroy()
	{
		CarQuestionDialog.dismissFor(this);
		store.close();
		super.onDestroy();
	}

	/** the header carries the name of the car whose trips are shown */
	private void showCarName()
	{
		TextView header = (TextView) findViewById(R.id.trip_header);
		if (header == null || store == null)
		{
			return;
		}
		String name = store.carName(store.selectedCarId());
		String title = demo ? getString(R.string.yaris_trips_demo) : getString(R.string.yaris_trips);
		header.setText(title + " \u00b7 " + name);
	}

	/** a trip can be moved to another car: the list is the other cars */
	private void askWhichCar(final long tripId)
	{
		final List<TripStore.Car> cars = store.cars();
		/* his point 3 after the push: "this car" is the car of the trip, not the car which
		   happens to be chosen. Comparing with the chosen car made a pick of that same car
		   do nothing at all, and the label sat on the wrong line. */
		final long current = store.carIdOfTrip(tripId);
		CharSequence[] names = new CharSequence[cars.size()];
		for (int i = 0; i < cars.size(); i++)
		{
			names[i] = cars.get(i).name
				+ (cars.get(i).id == current ? " " + getString(R.string.yaris_car_this) : "");
		}
		new AlertDialog.Builder(this)
			.setTitle(R.string.yaris_move_trip)
			.setItems(names, new DialogInterface.OnClickListener()
			{
				@Override
				public void onClick(DialogInterface dialog, int which)
				{
					long carId = cars.get(which).id;
					if (carId != current)
					{
						try
						{
							store.moveTripToCar(tripId, carId);
							// a trip which he moved by hand has no open question any more
							CarAnswer.forget(store, tripId);
						}
						catch (TripStore.Unavailable failure)
						{
							UiNotice.show(TripsActivity.this);
							return;
						}
						onResume();
					}
				}
			})
			.show();
	}

	/**
	 * The car which just connected matched no car or several: the trip is already
	 * recording, and the answer is written on it when he picks.
	 */
	private void askCarIfPending()
	{
		CarQuestionDialog.show(this, store);
	}

	/** the cars changed: the header and the list follow */
	void refreshCars()
	{
		onResume();
	}
}
