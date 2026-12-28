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
	/** the question which is on the screen, so two of them are never stacked */
	private static AlertDialog shown;

	/**
	 * The page which shows it. The dialog has a context of its own (the theme), so
	 * it cannot say which page it belongs to; this can, and it is cleared with the
	 * dialog.
	 */
	private static Activity shownPage;

	private CarQuestionDialog()
	{
		// static use only
	}

	/** @return true while a car question is on the screen */
	public static boolean isShowing()
	{
		return shown != null && shown.isShowing();
	}

	/**
	 * The page is going away (a rotation, another screen): close the question and
	 * forget it, so nothing is dismissed on a page which is already destroyed.
	 *
	 * @param activity the page which showed it
	 */
	public static void dismissFor(Activity activity)
	{
		if (activity == null || shownPage != activity)
		{
			return;
		}
		AlertDialog question = shown;
		shown = null;
		shownPage = null;
		if (question != null)
		{
			try
			{
				question.dismiss();
			}
			catch (RuntimeException ignored)
			{
				// the window is already gone: nothing is left to close
			}
		}
	}

	/**
	 * @param activity the page which asks
	 * @param store the store to read the cars from
	 * @return true when the question was shown
	 */
	public static boolean show(final Activity activity, TripStore store)
	{
		if (activity == null || activity.isFinishing() || store == null)
		{
			return false;
		}
		// the question is read from the database, so one which survived a restart
		// or a disconnect is asked too
		final CarQuestion open;
		try
		{
			open = store.openCarQuestions();
		}
		catch (TripStore.Unavailable failure)
		{
			UiNotice.show(activity);
			return false;
		}
		TripService.setCarQuestionPending(!open.isEmpty());
		final CarQuestion.Entry asked = open.first();
		if (asked == null)
		{
			return false;
		}
		if (isShowing())
		{
			if (shownPage == activity)
			{
				// already asked on this page
				return false;
			}
			// the page which asked it is no longer the one in front: the question
			// moves to this page instead of being stacked on the old one
			shown.dismiss();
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
		if (asked.startedMs > 0L)
		{
			// which trip this question is about, so an older one is not mistaken for
			// the trip which is recording now
			TextView when = new TextView(activity);
			when.setText(activity.getString(R.string.yaris_car_which_trip,
				android.text.format.DateFormat.format("dd MMM HH:mm", asked.startedMs)));
			frame.addView(when);
		}

		CharSequence[] names = new CharSequence[cars.size() + 1];
		for (int i = 0; i < cars.size(); i++)
		{
			names[i] = cars.get(i).name;
		}
		names[cars.size()] = activity.getString(R.string.yaris_car_add);

		ListView list = new ListView(activity);
		list.setAdapter(new ArrayAdapter<CharSequence>(activity,
			android.R.layout.simple_list_item_1, names));
		// the list is a view of its own, so the dialog does not close by itself: it
		// is closed here, on a choice and when the cars page is opened
		final AlertDialog[] dialog = new AlertDialog[1];
		list.setOnItemClickListener(new AdapterView.OnItemClickListener()
		{
			@Override
			public void onItemClick(AdapterView<?> parent, View view, int position, long id)
			{
				if (dialog[0] != null)
				{
					dialog[0].dismiss();
				}
				if (position >= cars.size())
				{
					// the cars page: the question comes back with the new car
					activity.startActivity(new Intent(activity, CarsActivity.class));
					return;
				}
				if (!TripService.answerCarQuestion(cars.get(position).id, asked.tripId, store))
				{
					// the trip did not move: the question stays and the page says why
					UiNotice.show(activity);
					return;
				}
				if (activity instanceof TripsActivity)
				{
					((TripsActivity) activity).refreshCars();
				}
			}
		});
		frame.addView(list);
		AlertDialog question = new AlertDialog.Builder(activity)
			.setTitle(R.string.yaris_car_which)
			.setView(frame)
			.setNegativeButton(android.R.string.cancel, new DialogInterface.OnClickListener()
			{
				@Override
				public void onClick(DialogInterface which, int button)
				{
					// he will answer later: the trip stays on the car it started on
					which.dismiss();
				}
			})
			.create();
		dialog[0] = question;
		question.setOnDismissListener(new DialogInterface.OnDismissListener()
		{
			@Override
			public void onDismiss(DialogInterface which)
			{
				if (shown == dialog[0])
				{
					shown = null;
					shownPage = null;
				}
			}
		});
		shown = question;
		shownPage = activity;
		question.show();
		return true;
	}
}
