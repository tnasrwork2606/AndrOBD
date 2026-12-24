/*
 * Yaris Monitor - the shared parts of the two cockpit pages
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;

/**
 * The two cockpit pages only read what the app already received: the freshest
 * readings in {@link LiveValues} and the running trip in {@link TripSnapshot}.
 * Nothing here sends a request or changes a service.
 * <p>
 * Every number is formatted outside {@link #onDraw(Canvas)} and only when it
 * changes, and every paint and shape is created once, so a frame allocates
 * nothing.
 */
public abstract class CockpitViewBase extends View
{
	/** how often the readings are looked at */
	protected static final long TICK_MS = 100L;

	protected static final int COLOR_BACKGROUND = 0xFF0E1116;
	protected static final int COLOR_FACE = 0xFF12161C;
	protected static final int COLOR_RIM = 0xFF8A8F98;
	protected static final int COLOR_RIM_LIGHT = 0xFFC9CED6;
	protected static final int COLOR_TEXT = 0xFFE8EAED;
	protected static final int COLOR_TEXT_DIM = 0xFF9AA0A6;
	protected static final int COLOR_NEEDLE = 0xFFE23B3B;
	protected static final int COLOR_CHAMPAGNE = 0xFFE9C48C;
	protected static final int COLOR_GREEN = 0xFF5BE08C;
	protected static final int COLOR_RED_ZONE = 0xFF7A1F1F;
	protected static final int COLOR_BAR_NEUTRAL_A = 0xFF6FA8DC;
	protected static final int COLOR_BAR_NEUTRAL_B = 0xFFC0C6CF;
	protected static final int COLOR_RECORDING = 0xFFE23B3B;

	protected final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
	protected final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
	protected final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
	protected final RectF shape = new RectF();
	protected final RectF shapeInner = new RectF();

	protected Typeface pageTypeface = Typeface.DEFAULT;

	protected TripSnapshot trip = TripSnapshot.EMPTY;
	protected boolean disconnected;
	protected boolean demo;
	protected boolean recording;

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable ticker = new Runnable()
	{
		@Override
		public void run()
		{
			refresh();
			if (running)
			{
				handler.postDelayed(this, TICK_MS);
			}
		}
	};
	private boolean running;
	private boolean visible = true;

	/** one formatted number, rebuilt only when the shown value changes */
	protected static final class Field
	{
		public String text = CockpitText.MISSING;
		public double shown = Double.NaN;

		/**
		 * @param value the reading
		 * @param decimals how many decimals to show
		 * @return true when the text changed
		 */
		public boolean set(double value, int decimals)
		{
			if (Double.isNaN(value))
			{
				if (CockpitText.MISSING.equals(text))
				{
					return false;
				}
				text = CockpitText.MISSING;
				shown = Double.NaN;
				return true;
			}
			if (!Double.isNaN(shown) && Math.abs(shown - value) < 0.0005)
			{
				return false;
			}
			shown = value;
			text = CockpitText.number(value, decimals);
			return true;
		}
	}

	public CockpitViewBase(Context context)
	{
		super(context);
		init();
	}

	public CockpitViewBase(Context context, AttributeSet attrs)
	{
		super(context, attrs);
		init();
	}

	private void init()
	{
		setBackgroundColor(COLOR_BACKGROUND);
		fill.setStyle(Paint.Style.FILL);
		stroke.setStyle(Paint.Style.STROKE);
		stroke.setStrokeCap(Paint.Cap.ROUND);
		text.setColor(COLOR_TEXT);
		text.setTextAlign(Paint.Align.CENTER);
	}

	/** the page typeface, or the system one when the bundled font is missing */
	protected void setPageTypeface(Typeface typeface)
	{
		pageTypeface = (typeface == null) ? Typeface.DEFAULT : typeface;
		text.setTypeface(pageTypeface);
	}

	/**
	 * Read the fresh values and rebuild the numbers that changed.
	 *
	 * @return true when something changed and the page has to be drawn again
	 */
	protected abstract boolean refreshValues(long now);

	/** redraw only when a value changed, or while a needle is still easing */
	private void refresh()
	{
		long now = System.currentTimeMillis();
		trip = TripService.snapshot(now);
		demo = trip.demo;
		recording = trip.recording;
		disconnected = !trip.connected && !trip.demo;
		boolean changed = refreshValues(now);
		if (changed || isEasing(now))
		{
			invalidate();
		}
	}

	/** @return true while a needle still has to move */
	protected boolean isEasing(long now)
	{
		return false;
	}

	/** look at the values now, for a fresh page */
	public void refreshNow()
	{
		refresh();
	}

	protected void startTicking()
	{
		if (running || !visible)
		{
			return;
		}
		running = true;
		handler.post(ticker);
	}

	protected void stopTicking()
	{
		running = false;
		handler.removeCallbacks(ticker);
	}

	@Override
	protected void onAttachedToWindow()
	{
		super.onAttachedToWindow();
		startTicking();
	}

	@Override
	protected void onDetachedFromWindow()
	{
		stopTicking();
		super.onDetachedFromWindow();
	}

	@Override
	protected void onVisibilityChanged(View changedView, int visibility)
	{
		super.onVisibilityChanged(changedView, visibility);
		visible = visibility == View.VISIBLE;
		if (visible)
		{
			startTicking();
		}
		else
		{
			stopTicking();
		}
	}

	@Override
	protected void onWindowVisibilityChanged(int visibility)
	{
		super.onWindowVisibilityChanged(visibility);
		if (visibility == View.VISIBLE && visible)
		{
			startTicking();
		}
		else
		{
			stopTicking();
		}
	}

	/** the reading of a PID, NaN when it is missing or too old to be called live */
	protected double value(int pid, long now)
	{
		return LiveValues.value(pid, now);
	}

	protected boolean isLandscape()
	{
		return getWidth() >= getHeight();
	}

	/** a readable size that still fits a large system font setting */
	protected float sp(float dp)
	{
		return dp * getResources().getDisplayMetrics().scaledDensity;
	}

	protected float dp(float value)
	{
		return value * getResources().getDisplayMetrics().density;
	}

	protected void drawText(Canvas canvas, String content, float x, float y, Paint paint)
	{
		if (content == null || content.length() == 0)
		{
			return;
		}
		canvas.drawText(content, x, y, paint);
	}

	protected void paintText(float sizePx, int color, boolean bold)
	{
		text.setTextSize(sizePx);
		text.setColor(color);
		text.setFakeBoldText(bold);
	}

	/** the recording mark above the page: a red dot with the word under it */
	protected void drawRecordingMarkAbove(Canvas canvas, float x, float dotY, float radius)
	{
		if (!recording)
		{
			return;
		}
		fill.setColor(COLOR_RECORDING);
		canvas.drawCircle(x, dotY, radius, fill);
		paintText(sp(13f), COLOR_RECORDING, true);
		canvas.drawText(getContext().getString(R.string.cockpit_recording), x,
			dotY + radius + sp(16f), text);
	}

	/** the recording mark at the end of a row: the word, and the dot on its right */
	protected void drawRecordingMarkAtEnd(Canvas canvas, float rightX, float y, float radius)
	{
		if (!recording)
		{
			return;
		}
		paintText(sp(13f), COLOR_RECORDING, true);
		text.setTextAlign(Paint.Align.RIGHT);
		float dotX = rightX - radius;
		canvas.drawText(getContext().getString(R.string.cockpit_recording), dotX - radius * 2f, y, text);
		text.setTextAlign(Paint.Align.CENTER);
		fill.setColor(COLOR_RECORDING);
		canvas.drawCircle(dotX, y - radius * 0.7f, radius, fill);
	}

	/**
	 * @param value a formatted number
	 * @param unitResource the unit string
	 * @return the number and its unit, or "--" when the number is missing
	 */
	protected String withUnit(String value, int unitResource)
	{
		if (value == null || CockpitText.MISSING.equals(value))
		{
			return CockpitText.MISSING;
		}
		return value + " " + getContext().getString(unitResource);
	}

	/** a bottom row cell: a dim label, and the bright value with its unit under it */
	protected void drawLabeledCell(Canvas canvas, float cx, float valueBaseline, String label,
	                              String value)
	{
		paintText(sp(12f), COLOR_TEXT_DIM, false);
		canvas.drawText(label, cx, valueBaseline - sp(19f), text);
		paintText(sp(20f), COLOR_TEXT, true);
		canvas.drawText(value, cx, valueBaseline, text);
	}

	/** the demo label, in the corner of the page */
	protected void drawDemoLabel(Canvas canvas, float x, float y)
	{
		if (!demo)
		{
			return;
		}
		paintText(sp(14f), COLOR_CHAMPAGNE, true);
		text.setTextAlign(Paint.Align.RIGHT);
		canvas.drawText(getContext().getString(R.string.cockpit_demo), x, y, text);
		text.setTextAlign(Paint.Align.CENTER);
	}

	/** the disconnected message, in the middle of the page */
	protected void drawDisconnected(Canvas canvas, float x, float y)
	{
		if (!disconnected)
		{
			return;
		}
		paintText(sp(20f), COLOR_TEXT_DIM, true);
		canvas.drawText(getContext().getString(R.string.cockpit_not_connected), x, y, text);
	}

	protected static int alpha(int color, int alphaValue)
	{
		return Color.argb(alphaValue, Color.red(color), Color.green(color), Color.blue(color));
	}
}
