/*
 * Yaris Monitor - fuel fill and calibration screen
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Records a fill up and, between two full tanks, compares the fuel actually
 * put in with the estimate. The correction factor is only applied after the
 * user confirms it, and the uncorrected estimate is kept either way.
 */
public class FuelFillActivity extends Activity
{
	private TripStore store;
	private boolean demo;
	private EditText litresField;
	private EditText priceField;
	private EditText odometerField;
	private CheckBox fullTankBox;
	private TextView suggestionView;
	private ListView fillsView;
	private FuelFillAdapter fillsAdapter;
	private Button applyButton;
	private TripStore.Suggestion suggestion;

	@Override
	protected void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_fuel_fill);
		setTitle(R.string.yaris_fuel);

		litresField = (EditText) findViewById(R.id.fuel_litres);
		priceField = (EditText) findViewById(R.id.fuel_price);
		odometerField = (EditText) findViewById(R.id.fuel_odometer);
		fullTankBox = (CheckBox) findViewById(R.id.fuel_full_tank);
		suggestionView = (TextView) findViewById(R.id.fuel_suggestion);
		fillsView = (ListView) findViewById(R.id.fuel_history);
		fillsAdapter = new FuelFillAdapter(this);
		fillsAdapter.setOnDeleteListener(new FuelFillAdapter.OnDeleteListener()
		{
			@Override
			public void onDelete(FuelFill fill)
			{
				confirmDelete(fill);
			}
		});
		fillsView.setAdapter(fillsAdapter);
		applyButton = (Button) findViewById(R.id.fuel_apply);

		fullTankBox.setChecked(true);

		Button saveButton = (Button) findViewById(R.id.fuel_save);
		saveButton.setOnClickListener(new View.OnClickListener()
		{
			@Override
			public void onClick(View view)
			{
				saveFill();
			}
		});
		applyButton.setOnClickListener(new View.OnClickListener()
		{
			@Override
			public void onClick(View view)
			{
				applyFactor();
			}
		});

		// demo and real fills live in two databases: never write one into the other
		demo = StoreChoice.useDemoStore(TripService.isRunning(),
			TripService.isDemoRecording(),
			CommService.medium == CommService.MEDIUM.DEMO);
		store = new TripStore(this, demo);
		setTitle(demo ? getString(R.string.yaris_fuel_demo) : getString(R.string.yaris_fuel));
		// the label is part of the layout, so the demo database is visible at once
		TextView header = (TextView) findViewById(R.id.fuel_header);
		if (header != null)
		{
			String title = demo ? getString(R.string.yaris_fuel_demo)
				: getString(R.string.yaris_fuel);
			String car = "";
			try
			{
				car = store.carName(store.selectedCarId());
			}
			catch (TripStore.Unavailable failure)
			{
				UiNotice.show(this);
			}
			header.setText(title + " \u00b7 " + car);
		}
		ScreenChrome.applyStatusBar(this);
	}

	@Override
	protected void onResume()
	{
		super.onResume();
		refresh();
	}

	@Override
	protected void onDestroy()
	{
		store.close();
		super.onDestroy();
	}

	private void saveFill()
	{
		String litresText = litresField.getText().toString().trim().replace(',', '.');
		double litres;
		try
		{
			litres = Double.parseDouble(litresText);
		}
		catch (NumberFormatException ex)
		{
			Toast.makeText(this, R.string.yaris_enter_litres, Toast.LENGTH_SHORT).show();
			return;
		}
		if (!(litres > 0.0))
		{
			Toast.makeText(this, R.string.yaris_enter_litres, Toast.LENGTH_SHORT).show();
			return;
		}

		Double price = parseOptional(priceField);
		Double odometer = parseOptional(odometerField);
		try
		{
			store.addFill(System.currentTimeMillis(), litres, fullTankBox.isChecked(), price,
				odometer, null);
		}
		catch (TripStore.Unavailable failure)
		{
			UiNotice.show(this);
			return;
		}

		litresField.setText("");
		priceField.setText("");
		odometerField.setText("");
		Toast.makeText(this, R.string.yaris_fill_saved, Toast.LENGTH_SHORT).show();
		refresh();
	}

	private Double parseOptional(EditText field)
	{
		String text = field.getText().toString().trim().replace(',', '.');
		if (TextUtils.isEmpty(text))
		{
			return null;
		}
		try
		{
			return Double.valueOf(Double.parseDouble(text));
		}
		catch (NumberFormatException ex)
		{
			return null;
		}
	}

	/** a fill is deleted only after the user confirms it */
	private void confirmDelete(final FuelFill fill)
	{
		new AlertDialog.Builder(this)
			.setTitle(R.string.yaris_delete_fill)
			.setMessage(String.format(Locale.getDefault(),
				getString(R.string.yaris_delete_fill_question),
				Double.valueOf(fill.litres),
				android.text.format.DateFormat.format("dd MMM HH:mm", fill.tsMs)))
			.setPositiveButton(R.string.yaris_delete, new DialogInterface.OnClickListener()
			{
				@Override
				public void onClick(DialogInterface dialog, int which)
				{
					try
					{
						store.deleteFill(fill.id);
					}
					catch (TripStore.Unavailable failure)
					{
						UiNotice.show(FuelFillActivity.this);
						return;
					}
					Toast.makeText(FuelFillActivity.this, R.string.yaris_fill_deleted,
						Toast.LENGTH_SHORT).show();
					refresh();
				}
			})
			.setNegativeButton(android.R.string.cancel, null)
			.show();
	}

	private void applyFactor()
	{
		if (suggestion == null || !suggestion.available || Double.isNaN(suggestion.factor))
		{
			return;
		}
		try
		{
			store.applyCalibration(suggestion);
		}
		catch (TripStore.Unavailable failure)
		{
			UiNotice.show(this);
			return;
		}
		Toast.makeText(this, R.string.yaris_factor_applied, Toast.LENGTH_SHORT).show();
		refresh();
	}

	private void refresh()
	{
		try
		{
			refreshFromDatabase();
		}
		catch (TripStore.Unavailable failure)
		{
			UiNotice.show(this);
		}
	}

	/** the readings of the page, from the database */
	private void refreshFromDatabase()
	{
		suggestion = store.suggestCalibration();
		if (!suggestion.available)
		{
			suggestionView.setText(R.string.yaris_calibration_need_two_tanks);
			applyButton.setEnabled(false);
		}
		else
		{
			StringBuilder text = new StringBuilder();
			text.append(getString(R.string.yaris_calibration_actual)).append(": ")
				.append(String.format(Locale.getDefault(), "%.2f", Double.valueOf(suggestion.actualLitres)))
				.append(" L\n");
			text.append(getString(R.string.yaris_calibration_estimated)).append(": ")
				.append(String.format(Locale.getDefault(), "%.2f", Double.valueOf(suggestion.estimatedLitres)))
				.append(" L");
			if (Double.isNaN(suggestion.factor))
			{
				text.append("\n").append(getString(R.string.yaris_calibration_no_factor));
			}
			else
			{
				text.append("\n").append(getString(R.string.yaris_calibration_factor)).append(": ")
					.append(String.format(Locale.getDefault(), "%.3f", Double.valueOf(suggestion.factor)));
			}
			if (!Double.isNaN(suggestion.odometerDeltaKm))
			{
				text.append("\n").append(getString(R.string.yaris_calibration_odometer)).append(": ")
					.append(String.format(Locale.getDefault(), "%.1f",
						Double.valueOf(suggestion.odometerDeltaKm))).append(" km");
			}
			if (suggestion.tripsMayBeMissing)
			{
				text.append("\n").append(getString(R.string.yaris_calibration_missing_trips));
			}
			double applied = store.getAppliedFactor();
			if (Math.abs(applied - 1.0) > 0.0001)
			{
				text.append("\n").append(getString(R.string.yaris_calibration_current)).append(": ")
					.append(String.format(Locale.getDefault(), "%.3f", Double.valueOf(applied)));
			}
			suggestionView.setText(text.toString());
			applyButton.setEnabled(!Double.isNaN(suggestion.factor)
				&& !FuelCalibration.isNegligible(suggestion.factor));
		}

		fillsAdapter.setFills(store.listFills(20));
	}
}
