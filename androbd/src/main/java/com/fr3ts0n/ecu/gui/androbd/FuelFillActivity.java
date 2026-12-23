/*
 * Yaris Monitor - fuel fill and calibration screen
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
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
	private EditText litresField;
	private EditText priceField;
	private EditText odometerField;
	private CheckBox fullTankBox;
	private TextView suggestionView;
	private TextView fillsView;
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
		fillsView = (TextView) findViewById(R.id.fuel_history);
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

		store = new TripStore(this, false);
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
		store.addFill(System.currentTimeMillis(), litres, fullTankBox.isChecked(), price, odometer, null);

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

	private void applyFactor()
	{
		if (suggestion == null || !suggestion.available || Double.isNaN(suggestion.factor))
		{
			return;
		}
		store.applyCalibration(suggestion);
		Toast.makeText(this, R.string.yaris_factor_applied, Toast.LENGTH_SHORT).show();
		refresh();
	}

	private void refresh()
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

		StringBuilder history = new StringBuilder();
		for (FuelFill fill : store.listFills(10))
		{
			history.append(android.text.format.DateFormat.format("dd MMM HH:mm", fill.tsMs))
				.append("   ")
				.append(String.format(Locale.getDefault(), "%.2f", Double.valueOf(fill.litres)))
				.append(" L");
			if (fill.fullTank)
			{
				history.append("  *");
			}
			history.append("\n");
		}
		if (history.length() == 0)
		{
			history.append(getString(R.string.yaris_no_data));
		}
		fillsView.setText(history.toString());
	}
}
