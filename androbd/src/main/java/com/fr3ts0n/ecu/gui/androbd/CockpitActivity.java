/*
 * Yaris Monitor - the cockpit screen with its two pages
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.Toast;

/**
 * One screen, two pages: the luxury car and the aircraft. It only shows values
 * the recorder already received, so opening, closing or swiping it never
 * touches the connection or the trip.
 */
public class CockpitActivity extends Activity
{
	/** the page setting, remembered between visits */
	public static final String PREF_PAGE = "cockpit_page";
	/** the red zone setting in rpm, 0 when it is off */
	public static final String PREF_RED_ZONE = "cockpit_red_zone";

	private static final int PAGE_CAR = 0;
	private static final int PAGE_AIRCRAFT = 1;

	private SharedPreferences prefs;
	private CockpitCarView carView;
	private CockpitAircraftView aircraftView;
	private GestureDetector gestures;
	private int page;

	@Override
	protected void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);
		// the screen stays on while it is open, and it is full screen
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		requestFullScreen();
		setContentView(R.layout.activity_cockpit);

		prefs = PreferenceManager.getDefaultSharedPreferences(this);
		carView = (CockpitCarView) findViewById(R.id.cockpit_car);
		aircraftView = (CockpitAircraftView) findViewById(R.id.cockpit_aircraft);
		carView.setRedZone(prefs.getInt(PREF_RED_ZONE, RedZone.OFF));

		page = prefs.getInt(PREF_PAGE, PAGE_CAR);
		showPage(page);

		gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener()
		{
			@Override
			public boolean onFling(MotionEvent first, MotionEvent second, float velocityX,
			                       float velocityY)
			{
				if (first == null || second == null)
				{
					return false;
				}
				float dx = second.getX() - first.getX();
				if (Math.abs(dx) < dp(60f) || Math.abs(dx) < Math.abs(second.getY() - first.getY()))
				{
					return false;
				}
				showPage(dx < 0 ? PAGE_AIRCRAFT : PAGE_CAR);
				return true;
			}
		});

		findViewById(android.R.id.content).addOnLayoutChangeListener(
			new View.OnLayoutChangeListener()
			{
				@Override
				public void onLayoutChange(View view, int left, int top, int right, int bottom,
				                           int oldLeft, int oldTop, int oldRight, int oldBottom)
				{
					placeMenuButton();
				}
			});

		ImageButton menu = (ImageButton) findViewById(R.id.cockpit_menu);
		menu.setOnClickListener(new View.OnClickListener()
		{
			@Override
			public void onClick(View view)
			{
				showMenu(view);
			}
		});

		// the mark button: one tap marks the moment, with a short confirmation
		ImageButton mark = (ImageButton) findViewById(R.id.cockpit_mark);
		mark.setOnClickListener(new View.OnClickListener()
		{
			@Override
			public void onClick(View view)
			{
				long now = System.currentTimeMillis();
				boolean marked = TripService.requestMark(CockpitActivity.this);
				// the confirmation says when the moment was marked, not the button name
				Toast.makeText(CockpitActivity.this,
					marked ? getString(R.string.graph_mark_saved, GraphText.timeOfDay(now))
						: getString(R.string.graph_mark_no_trip),
					Toast.LENGTH_SHORT).show();
			}
		});
	}

	private void requestFullScreen()
	{
		Window window = getWindow();
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
		{
			window.setDecorFitsSystemWindows(false);
		}
		View decor = window.getDecorView();
		decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
			| View.SYSTEM_UI_FLAG_FULLSCREEN
			| View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
			| View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
	}

	private float dp(float value)
	{
		return value * getResources().getDisplayMetrics().density;
	}

	@Override
	protected void onResume()
	{
		super.onResume();
		// the car question is never asked over the cockpit: a small line says it
		// will be asked when he leaves this screen
		android.view.View question = findViewById(R.id.cockpit_car_question);
		if (question != null)
		{
			question.setVisibility(TripService.isCarQuestionPending()
				? android.view.View.VISIBLE : android.view.View.GONE);
		}
	}

	@Override
	public boolean onTouchEvent(MotionEvent event)
	{
		return gestures != null && gestures.onTouchEvent(event);
	}

	private void showPage(int newPage)
	{
		page = (newPage == PAGE_AIRCRAFT) ? PAGE_AIRCRAFT : PAGE_CAR;
		carView.setVisibility(page == PAGE_CAR ? View.VISIBLE : View.GONE);
		aircraftView.setVisibility(page == PAGE_AIRCRAFT ? View.VISIBLE : View.GONE);
		if (page == PAGE_CAR)
		{
			carView.refreshNow();
		}
		else
		{
			aircraftView.refreshNow();
		}
		placeMenuButton();
		prefs.edit().putInt(PREF_PAGE, page).apply();
	}

	private int placedSize = -1;
	private int placedX = Integer.MIN_VALUE;
	private int placedY = Integer.MIN_VALUE;

	/**
	 * The menu button is placed by the page layout, so it always sits in the
	 * space the page leaves free and never on a label, at 48dp across at least.
	 * <p>
	 * Setting layout parameters asks for another layout, which calls this again,
	 * so nothing is set unless the size or the place really changed: otherwise
	 * the screen would lay itself out again on every frame.
	 */
	private void placeMenuButton()
	{
		ImageButton menu = (ImageButton) findViewById(R.id.cockpit_menu);
		CockpitGeometry layout = (page == PAGE_CAR) ? carView.geometry() : aircraftView.geometry();
		if (layout == null)
		{
			return;
		}
		placeMarkButton(layout);
		int size = Math.round(layout.menuRadius * 2f);
		int x = Math.round(layout.menuCx - layout.menuRadius);
		int y = Math.round(layout.menuCy - layout.menuRadius);
		if (size == placedSize && x == placedX && y == placedY)
		{
			return;
		}
		FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) menu.getLayoutParams();
		params.width = size;
		params.height = size;
		params.gravity = Gravity.TOP | Gravity.LEFT;
		params.setMargins(x, y, 0, 0);
		placedSize = size;
		placedX = x;
		placedY = y;
		menu.setLayoutParams(params);
	}

	/** the mark button is placed by the page layout, like the menu button */
	private void placeMarkButton(CockpitGeometry layout)
	{
		ImageButton mark = (ImageButton) findViewById(R.id.cockpit_mark);
		if (mark == null)
		{
			return;
		}
		int width = Math.round(layout.markW);
		int height = Math.round(layout.markH);
		int x = Math.round(layout.markCx - layout.markW / 2f);
		int y = Math.round(layout.markCy - layout.markH / 2f);
		if (width == placedMarkWidth && height == placedMarkHeight
			&& x == placedMarkX && y == placedMarkY)
		{
			return;
		}
		FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) mark.getLayoutParams();
		params.width = width;
		params.height = height;
		params.gravity = Gravity.TOP | Gravity.LEFT;
		params.setMargins(x, y, 0, 0);
		placedMarkWidth = width;
		placedMarkHeight = height;
		placedMarkX = x;
		placedMarkY = y;
		mark.setLayoutParams(params);
	}

	private int placedMarkWidth = -1;
	private int placedMarkHeight = -1;
	private int placedMarkX = Integer.MIN_VALUE;
	private int placedMarkY = Integer.MIN_VALUE;

	private void showMenu(View anchor)
	{
		PopupMenu menu = new PopupMenu(this, anchor);
		menu.getMenu().add(0, 1, 0, R.string.cockpit_menu_back);
		menu.getMenu().add(0, 2, 1, R.string.yaris_trips);
		menu.getMenu().add(0, 3, 2, R.string.cockpit_red_zone);
		menu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener()
		{
			@Override
			public boolean onMenuItemClick(android.view.MenuItem item)
			{
				switch (item.getItemId())
				{
					case 1:
						finish();
						return true;
					case 2:
						startActivity(new Intent(CockpitActivity.this, TripsActivity.class));
						return true;
					case 3:
						showRedZoneDialog();
						return true;
					default:
						return false;
				}
			}
		});
		menu.show();
	}

	private void showRedZoneDialog()
	{
		final int[] choices = new int[]{
			RedZone.OFF, 4000, 5000, 6000, 7000
		};
		final String[] labels = new String[choices.length];
		labels[0] = getString(R.string.cockpit_red_zone_off);
		for (int i = 1; i < choices.length; i++)
		{
			labels[i] = choices[i] + " rpm";
		}
		int current = prefs.getInt(PREF_RED_ZONE, RedZone.OFF);
		int selected = 0;
		for (int i = 0; i < choices.length; i++)
		{
			if (choices[i] == RedZone.normalize(current))
			{
				selected = i;
			}
		}
		new AlertDialog.Builder(this)
			.setTitle(R.string.cockpit_red_zone)
			.setSingleChoiceItems(labels, selected, new DialogInterface.OnClickListener()
			{
				@Override
				public void onClick(DialogInterface dialog, int which)
				{
					int setting = RedZone.normalize(choices[which]);
					prefs.edit().putInt(PREF_RED_ZONE, setting).apply();
					carView.setRedZone(setting);
					dialog.dismiss();
				}
			})
			.setNegativeButton(android.R.string.cancel, null)
			.show();
	}
}
