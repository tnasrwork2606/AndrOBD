/*
 * Yaris Monitor - the shared parts of the two cockpit pages
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ObdProt;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * The two cockpit pages only read what the app already received: the freshest
 * readings in {@link LiveValues} and the published trip in {@link TripSnapshot}.
 * Nothing here sends a request or changes a service.
 * <p>
 * Every number is formatted outside {@link #onDraw(Canvas)} and only when it
 * changes, the layout is worked out once per size in {@link CockpitGeometry},
 * and every paint, shader and shape is created there too, so a frame allocates
 * nothing. Ages are measured on the elapsed clock, which never goes back.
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
	protected static final int COLOR_RED_ZONE = 0xFFE23B3B;
	protected static final int COLOR_BAR_NEUTRAL_A = 0xFF6FA8DC;
	protected static final int COLOR_BAR_NEUTRAL_B = 0xFFC0C6CF;
	protected static final int COLOR_RECORDING = 0xFFE23B3B;
	/** the tape background of page D, visible against the page */
	protected static final int COLOR_TAPE = 0xFF1C2428;

	protected final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
	protected final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
	protected final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
	protected final Paint measurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	protected final RectF shape = new RectF();
	protected final RectF shapeInner = new RectF();

	protected Typeface pageTypeface = Typeface.DEFAULT;
	protected Typeface pageBoldTypeface = Typeface.DEFAULT_BOLD;

	protected final CockpitLabels labels = new CockpitLabels();
	protected CockpitGeometry geometry;

	protected TripSnapshot trip = TripSnapshot.EMPTY;
	protected boolean disconnected;
	/** the link is up but the answers have stopped: the numbers are not live */
	protected boolean reconnecting;
	/** the link is up and the adapter is still setting itself up */
	protected boolean connecting;

	/** his point 1 after b14: the car does not answer before the engine starts */
	protected boolean carNotReady;
	protected boolean demo;
	protected boolean recording;

	/** measures text with the page font, for the layout */
	protected final CockpitGeometry.TextMeasure textMeasure =
		new CockpitGeometry.TextMeasure()
		{
			@Override
			public float width(String content, float sizePx, boolean bold)
			{
				measurePaint.setTextSize(sizePx);
				measurePaint.setTypeface(bold ? pageBoldTypeface : pageTypeface);
				return measurePaint.measureText(content == null ? "" : content);
			}
		};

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
		measurePaint.setStyle(Paint.Style.FILL);
	}

	/** the page typeface, or the system one when the bundled font is missing */
	protected void setPageTypeface(Typeface typeface)
	{
		pageTypeface = (typeface == null) ? Typeface.DEFAULT : typeface;
		pageBoldTypeface = pageTypeface;
		text.setTypeface(pageTypeface);
		measurePaint.setTypeface(pageTypeface);
	}

	/** fill the page words from the resources */
	protected abstract void loadLabels();

	/**
	 * Build the page layout and everything that depends on its size.
	 *
	 * @param w the width in pixels
	 * @param h the height in pixels
	 */
	protected abstract void buildLayout(float w, float h);

	/**
	 * Read the fresh values and rebuild the numbers that changed.
	 *
	 * @param now elapsed time in milliseconds
	 * @return true when something changed and the page has to be drawn again
	 */
	protected abstract boolean refreshValues(long now);

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh)
	{
		super.onSizeChanged(w, h, oldw, oldh);
		loadLabels();
		buildLayout(w, h);
	}

	/** redraw only when a value changed, or while a needle is still easing */
	private void refresh()
	{
		long now = SystemClock.elapsedRealtime();
		trip = TripService.snapshot();
		demo = trip.demo;
		recording = trip.recording;
		disconnected = !trip.connected && !trip.demo;
		reconnecting = trip.liveDataStalled;
		/* his point 1 after b14: a car which is not ready shows the words, not old numbers.
		   His point 5: a car which is only quiet keeps b13's recovery and the reconnecting
		   line, and the words come after the two minutes. */
		carNotReady = CarNotReadyRule.saysStartTheEngine(ObdProt.currentTimeMs());
		// the same rule as the OBD Data list: after a reset the message stays on until
		// a new live answer has arrived
		connecting = LiveDataPolicy.message(reconnecting, TripService.isSetupSlow(),
			TripService.isRecovering()) == LiveDataPolicy.MESSAGE_CONNECTING;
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

	/** @return the layout of this page, or null before it has been measured */
	public CockpitGeometry geometry()
	{
		return geometry;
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

	/**
	 * The reading of a PID, NaN when it is missing or too old to be called live. While
	 * the link is up but its answers have stopped, every reading is missing: the last
	 * number is from before the silence and showing it would look live.
	 */
	protected double value(int pid, long now)
	{
		return (reconnecting || carNotReady) ? Double.NaN : LiveValues.value(pid, now);
	}

	/** a readable size, for text that should follow the system font setting */
	protected float sp(float dp)
	{
		return dp * getResources().getDisplayMetrics().scaledDensity;
	}

	protected float dp(float value)
	{
		return value * getResources().getDisplayMetrics().density;
	}

	protected void paintText(float sizePx, int color, boolean bold)
	{
		text.setTextSize(sizePx);
		text.setColor(color);
		text.setTypeface(bold ? pageBoldTypeface : pageTypeface);
		text.setFakeBoldText(false);
	}

	/**
	 * @param value a formatted number
	 * @param unit the unit string
	 * @return the number and its unit, or "--" when the number is missing
	 */
	protected String withUnit(String value, String unit)
	{
		if (value == null || CockpitText.MISSING.equals(value))
		{
			return CockpitText.MISSING;
		}
		return value + " " + unit;
	}

	/** the bottom row: a dim label, the bright value under it */
	protected void drawCells(Canvas canvas)
	{
		if (geometry == null)
		{
			return;
		}
		for (int i = 0; i < geometry.cellCount; i++)
		{
			paintText(geometry.cellLabelSize, COLOR_TEXT_DIM, false);
			canvas.drawText(geometry.cellLabel[i], geometry.cellCx[i],
				geometry.cellLabelY[i], text);
			paintText(geometry.cellValueSize, COLOR_TEXT, true);
			canvas.drawText(cellValueText(i), geometry.cellCx[i], geometry.cellValueY[i], text);
		}
	}

	/** @param index the cell @return the value a cell shows */
	protected abstract String cellValueText(int index);

	/** the recording mark: a red dot and the word, only while a trip is recorded */
	protected void drawRecordingMark(Canvas canvas)
	{
		if (!recording || geometry == null)
		{
			return;
		}
		float radius = geometry.recordingDotRadius;
		if (geometry.recordingStyle == CockpitGeometry.RECORDING_ABOVE)
		{
			fill.setColor(COLOR_RECORDING);
			canvas.drawCircle(geometry.recordingX, geometry.recordingY, radius, fill);
			paintText(geometry.recordingTextSize, COLOR_RECORDING, true);
			canvas.drawText(labels.recording, geometry.recordingX,
				geometry.recordingY + radius + geometry.recordingTextSize, text);
		}
		else
		{
			paintText(geometry.recordingTextSize, COLOR_RECORDING, true);
			text.setTextAlign(Paint.Align.RIGHT);
			canvas.drawText(labels.recording, geometry.recordingX - radius * 3f,
				geometry.recordingY, text);
			text.setTextAlign(Paint.Align.CENTER);
			fill.setColor(COLOR_RECORDING);
			canvas.drawCircle(geometry.recordingX - radius, geometry.recordingY
				- geometry.recordingTextSize * 0.3f, radius, fill);
		}
	}

	/** the demo label, in the corner of the page */
	protected void drawDemoLabel(Canvas canvas)
	{
		if (!demo)
		{
			return;
		}
		paintText(geometry == null ? sp(14f) : geometry.cellLabelSize * 1.2f, COLOR_CHAMPAGNE, true);
		text.setTextAlign(Paint.Align.RIGHT);
		canvas.drawText(labels.demo, getWidth() - dp(12f), dp(20f), text);
		text.setTextAlign(Paint.Align.CENTER);
	}

	/**
	 * The message while the link is up but its answers have stopped. The numbers on
	 * the page are from before the silence, so the page says they are being brought
	 * back instead of showing them as if they were live.
	 */
	/**
	 * true on a page whose landscape layout leaves a free band between its two
	 * tapes: the message then goes there, centred, instead of into a corner
	 */
	protected boolean messageBetweenTapes;

	protected void drawReconnecting(Canvas canvas)
	{
		if ((!reconnecting && !connecting && !carNotReady) || disconnected)
		{
			return;
		}
		if (messageBetweenTapes && geometry != null && geometry.landscape)
		{
			drawMessageBetweenTapes(canvas);
			return;
		}
		// its own place, in the bright text colour: the recording mark owns the top
		// centre of the pages which draw it above the dials, and the bottom right
		// end of the pages which draw it at the end, so the message takes the corner
		// that mark leaves free
		float size = geometry == null ? sp(16f) : geometry.cellLabelSize * 1.1f;
		String message = carNotReady ? labels.carNotReady
			: (reconnecting ? labels.reconnecting : labels.connecting);
		paintText(size, COLOR_TEXT, true);
		text.setTextAlign(Paint.Align.LEFT);
		boolean markAbove = geometry == null
			|| geometry.recordingStyle == CockpitGeometry.RECORDING_ABOVE;
		// the pages which draw the mark at the end keep the message above their last
		// row, never on the last line of the screen: the phone's navigation bar or
		// gesture line is there, and the page does not know its insets
		float baseline = markAbove ? dp(10f) + size
			: (geometry.separatorY > 0f ? geometry.separatorY - size * 0.6f
				: getHeight() - dp(28f));
		canvas.drawText(message, dp(12f), baseline, text);
		text.setTextAlign(Paint.Align.CENTER);
	}

	/**
	 * The message in the free band of a landscape page: between the two tapes,
	 * under the battery bar and above the divider, centred. The corner it used to
	 * take is on the speed tape at this size.
	 */
	private void drawMessageBetweenTapes(Canvas canvas)
	{
		float size = geometry.cellLabelSize * 1.1f;
		String message = carNotReady ? labels.carNotReady
			: (reconnecting ? labels.reconnecting : labels.connecting);
		paintText(size, COLOR_TEXT, true);
		float middle = (geometry.speedTapeRight + geometry.rpmTapeLeft) / 2f;
		float baseline = geometry.batteryBarY
			+ (geometry.separatorY - geometry.batteryBarY) * 0.55f + size * 0.35f;
		text.setTextAlign(Paint.Align.CENTER);
		canvas.drawText(message, middle, baseline, text);
		text.setTextAlign(Paint.Align.LEFT);
	}

	/** the disconnected message, in the middle of the page */
	protected void drawDisconnected(Canvas canvas)
	{
		if (!disconnected)
		{
			return;
		}
		float size = geometry == null ? sp(20f) : geometry.cellValueSize * 1.3f;
		paintText(size, COLOR_TEXT_DIM, true);
		canvas.drawText(labels.notConnected, getWidth() / 2f, getHeight() / 2f, text);
	}

	protected static int alpha(int color, int alphaValue)
	{
		return Color.argb(alphaValue, Color.red(color), Color.green(color), Color.blue(color));
	}
}
