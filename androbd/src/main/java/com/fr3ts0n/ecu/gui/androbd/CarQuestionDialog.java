/*
 * Yaris Monitor - which car is this
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.List;

/**
 * The question asked when a car connects which matches no car or several.
 * <p>
 * The note and the list cannot share one dialog: a message set with setMessage
 * hides the items. So the note is a view of its own above the list, and "Add a
 * car" is the last row of the list.
 */
public final class CarQuestionDialog
{
	private CarQuestionDialog()
	{
		// static use only
	}

	/**
	 * @param activity the page which asks
	 * @param store the store to read the cars from
	 * @return true when the question was shown
	 */
	public static boolean show(final Activity activity, TripStore store)
	{
		if (activity == null || activity.isFinishing() || store == null
			|| !TripService.isCarQuestionPending())
		{
			return false;
		}
		final List<TripStore.Car> cars;
		try
		{
			cars = store.cars();
		}
		catch (TripStore.Unavailable failure)
		{
			UiNotice.show(activity);
			return false;
		}
		int pad = (int) (16f * activity.getResources().getDisplayMetrics().density);
		LinearLayout frame = new LinearLayout(activity);
		frame.setOrientation(LinearLayout.VERTICAL);
		frame.setPadding(pad, pad, pad, 0);
		TextView note = new TextView(activity);
		note.setText(R.string.yaris_car_which_note);
		frame.addView(note);

		CharSequence[] names = new CharSequence[cars.size() + 1];
		for (int i = 0; i < cars.size(); i++)
		{
			names[i] = cars.get(i).name;
		}
		names[cars.size()] = activity.getString(R.string.yaris_car_add);

		ListView list = new ListView(activity);
		list.setAdapter(new ArrayAdapter<CharSequence>(activity,
			android.R.layout.simple_list_item_1, names));
		list.setOnItemClickListener(new AdapterView.OnItemClickListener()
		{
			@Override
			public void onItemClick(AdapterView<?> parent, View view, int position, long id)
			{
				if (position >= cars.size())
				{
					activity.startActivity(new Intent(activity, CarsActivity.class));
					return;
				}
				TripService.answerCarQuestion(cars.get(position).id);
				if (activity instanceof TripsActivity)
				{
					((TripsActivity) activity).refreshCars();
				}
			}
		});
		frame.addView(list);
		new AlertDialog.Builder(activity)
			.setTitle(R.string.yaris_car_which)
			.setView(frame)
			.setNegativeButton(android.R.string.cancel, new DialogInterface.OnClickListener()
			{
				@Override
				public void onClick(DialogInterface dialog, int which)
				{
					// he will answer later: the trip stays on the car it started on
					dialog.dismiss();
				}
			})
			.show();
		return true;
	}
}
