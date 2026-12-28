/*
 * Yaris Monitor - the cars he drives
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The cars: add one, rename it, give its engine size, and choose the one the
 * pages show. The Yaris is always first.
 */
public class CarsActivity extends Activity
{
	private TripStore store;
	private CarAdapter adapter;

	@Override
	protected void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_cars);
		setTitle(R.string.yaris_cars);
		store = new TripStore(this, StoreChoice.useDemoStore(TripService.isRunning(),
			TripService.isDemoRecording(), CommService.medium == CommService.MEDIUM.DEMO));

		ListView list = (ListView) findViewById(R.id.cars_list);
		adapter = new CarAdapter();
		list.setAdapter(adapter);
		// a touch chooses the car the pages show, a long touch edits it
		list.setOnItemClickListener(new AdapterView.OnItemClickListener()
		{
			@Override
			public void onItemClick(AdapterView<?> parent, View view, int position, long id)
			{
				try
				{
					store.setSelectedCarId(adapter.getItemId(position));
				}
				catch (TripStore.Unavailable failure)
				{
					UiNotice.show(CarsActivity.this);
				}
				adapter.reload();
			}
		});
		list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener()
		{
			@Override
			public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id)
			{
				editCar(adapter.cars.get(position));
				return true;
			}
		});
		Button add = (Button) findViewById(R.id.cars_add);
		add.setOnClickListener(new View.OnClickListener()
		{
			@Override
			public void onClick(View view)
			{
				editCar(null);
			}
		});
		ScreenChrome.applyStatusBar(this);
	}

	@Override
	protected void onResume()
	{
		super.onResume();
		try
		{
			adapter.reload();
		}
		catch (TripStore.Unavailable failure)
		{
			UiNotice.show(this);
		}
	}

	/** add a car, or change the name and engine size of one which exists */
	private void editCar(final TripStore.Car car)
	{
		LinearLayout box = new LinearLayout(this);
		box.setOrientation(LinearLayout.VERTICAL);
		int pad = (int) (16f * getResources().getDisplayMetrics().density);
		box.setPadding(pad, pad, pad, pad);

		final EditText name = new EditText(this);
		name.setHint(R.string.yaris_car_name);
		name.setInputType(InputType.TYPE_CLASS_TEXT);
		if (car != null)
		{
			name.setText(car.name);
		}
		box.addView(name);

		final EditText cc = new EditText(this);
		cc.setHint(R.string.yaris_car_cc);
		cc.setInputType(InputType.TYPE_CLASS_NUMBER);
		if (car != null && car.engineCc != null)
		{
			cc.setText(String.valueOf(car.engineCc.intValue()));
		}
		box.addView(cc);

		new AlertDialog.Builder(this)
			.setTitle(car == null ? R.string.yaris_car_add : R.string.yaris_car_edit)
			.setView(box)
			.setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener()
			{
				@Override
				public void onClick(DialogInterface dialog, int which)
				{
					String carName = name.getText().toString().trim();
					if (carName.length() == 0)
					{
						return;
					}
					Integer size = parseCc(cc.getText().toString());
					try
					{
						if (car == null)
						{
							long id = store.addCar(carName, size);
							if (id > 0)
							{
								store.setSelectedCarId(id);
							}
						}
						else
						{
							store.renameCar(car.id, carName);
							store.setEngineCc(car.id, size);
						}
					}
					catch (TripStore.Unavailable failure)
					{
						UiNotice.show(CarsActivity.this);
						return;
					}
					adapter.reload();
				}
			})
			.setNegativeButton(android.R.string.cancel, null)
			.show();
	}

	/** @return the engine size, or null when the field is empty or not a number */
	static Integer parseCc(String text)
	{
		if (text == null)
		{
			return null;
		}
		String trimmed = text.trim();
		if (trimmed.length() == 0)
		{
			return null;
		}
		try
		{
			int value = Integer.parseInt(trimmed);
			return value > 0 ? Integer.valueOf(value) : null;
		}
		catch (NumberFormatException notANumber)
		{
			return null;
		}
	}

	/** the cars, with the chosen one marked */
	private final class CarAdapter extends BaseAdapter
	{
		private List<TripStore.Car> cars = new ArrayList<TripStore.Car>();

		void reload()
		{
			try
			{
				cars = store.cars();
			}
			catch (TripStore.Unavailable failure)
			{
				// the database did not open: the list stays empty and the page says why
				cars = new ArrayList<TripStore.Car>();
				UiNotice.show(CarsActivity.this);
			}
			notifyDataSetChanged();
		}

		@Override
		public int getCount()
		{
			return cars.size();
		}

		@Override
		public Object getItem(int position)
		{
			return cars.get(position);
		}

		@Override
		public long getItemId(int position)
		{
			return cars.get(position).id;
		}

		@Override
		public View getView(int position, View convertView, ViewGroup parent)
		{
			TextView row = convertView instanceof TextView ? (TextView) convertView
				: new TextView(CarsActivity.this);
			TripStore.Car car = cars.get(position);
			int pad = (int) (12f * getResources().getDisplayMetrics().density);
			row.setPadding(pad, pad, pad, pad);
			row.setTextAppearance(CarsActivity.this, android.R.style.TextAppearance_Medium);
			StringBuilder text = new StringBuilder(car.name);
			if (car.engineCc != null)
			{
				text.append(" \u00b7 ").append(car.engineCc.intValue()).append(" cc");
			}
			if (car.id == store.selectedCarId())
			{
				text.append(" \u2713");
			}
			row.setText(text.toString());
			return row;
		}
	}
}
