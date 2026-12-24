/*
 * Yaris Monitor - cockpit page D, the aircraft
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;

/**
 * Two scrolling tapes, two arc gauges and two bars. The bars are drawn in
 * neutral colours on purpose: there are no confirmed normal limits for this car,
 * so a green band would claim something the app does not know. There is no alert
 * box: the app has nothing confirmed to warn about yet.
 */
public final class CockpitAircraftView extends CockpitViewBase
{
	/** coolant bar range */
	public static final double COOLANT_MIN_C = 40.0;
	public static final double COOLANT_MAX_C = 120.0;
	/** battery bar range */
	public static final double BATTERY_MIN_V = 11.0;
	public static final double BATTERY_MAX_V = 16.0;

	/** where the arc gauges start, in canvas degrees: lower left */
	private static final float ARC_START = 160f;
	/** how far the arc gauges run */
	private static final float ARC_SWEEP = 220f;

	private static final int BATTERY_PID = 0x42;
	private static final int LOAD_PID = 0x04;

	private final Field speedText = new Field();
	private final Field rpmText = new Field();
	private final Field throttleText = new Field();
	private final Field loadText = new Field();
	private final Field distanceText = new Field();
	private final Field fuelText = new Field();
	private final Field consumptionText = new Field();
	private final Field coolantText = new Field();
	private final Field batteryText = new Field();

	private String consumptionLabel = "";
	private String distanceCell = CockpitText.MISSING;
	private String fuelCell = CockpitText.MISSING;
	private String coolantCell = CockpitText.MISSING;
	private String batteryCell = CockpitText.MISSING;
	private String throttleCell = CockpitText.MISSING;
	private String loadCell = CockpitText.MISSING;

	private final TapeLabels speedLabels = new TapeLabels(10.0);
	private final TapeLabels rpmLabels = new TapeLabels(500.0);

	// geometry
	private float speedTapeX;
	private float rpmTapeX;
	private float tapeHalfWidth;
	private float tapeCenterY;
	private float tapeHalfHeight;
	private float pixelsPerLabel;
	private float headerY;
	private float gaugeLeftCx;
	private float gaugeRightCx;
	private float gaugeCy;
	private float gaugeRadius;
	private float gaugeLabelY;
	private float gaugeValueY;
	private float barLeft;
	private float barRight;
	private float barTextLeft;
	private float barTextRight;
	private float coolantBarY;
	private float batteryBarY;
	private float separatorY;
	private float bottomRowY;

	private double speedNow = Double.NaN;
	private double rpmNow = Double.NaN;

	/**
	 * The numbers written beside a tape. They are rebuilt when the reading or
	 * the size changes, never on every frame, so drawing allocates nothing.
	 */
	private static final class TapeLabels
	{
		final double step;
		final String[] texts = new String[64];
		int count;
		double middle = Double.NaN;
		double first;
		float geometry = -1f;

		TapeLabels(double step)
		{
			this.step = step;
		}
	}

	public CockpitAircraftView(Context context)
	{
		super(context);
		initPage();
	}

	public CockpitAircraftView(Context context, AttributeSet attrs)
	{
		super(context, attrs);
		initPage();
	}

	private void initPage()
	{
		setPageTypeface(Fonts.b612(getContext()));
		consumptionLabel = getContext().getString(R.string.cockpit_per_100km);
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh)
	{
		super.onSizeChanged(w, h, oldw, oldh);
		boolean landscape = w >= h;
		if (landscape)
		{
			tapeHalfWidth = w * 0.105f;
			speedTapeX = w * 0.14f;
			rpmTapeX = w * 0.86f;
			tapeCenterY = h * 0.45f;
			tapeHalfHeight = h * 0.335f;
			pixelsPerLabel = h * 0.072f;
			headerY = h * 0.075f;
			gaugeRadius = Math.min(w * 0.075f, h * 0.13f);
			gaugeLeftCx = w * 0.405f;
			gaugeRightCx = w * 0.56f;
			gaugeCy = h * 0.34f;
			gaugeLabelY = h * 0.145f;
			gaugeValueY = h * 0.395f;
			barLeft = w * 0.39f;
			barRight = w * 0.56f;
			barTextLeft = w * 0.375f;
			barTextRight = w * 0.585f;
			coolantBarY = h * 0.505f;
			batteryBarY = h * 0.575f;
			separatorY = h * 0.815f;
			bottomRowY = h * 0.905f;
		}
		else
		{
			tapeHalfWidth = w * 0.13f;
			speedTapeX = w * 0.20f;
			rpmTapeX = w * 0.80f;
			tapeCenterY = h * 0.20f;
			tapeHalfHeight = h * 0.135f;
			pixelsPerLabel = h * 0.033f;
			headerY = h * 0.045f;
			gaugeRadius = Math.min(w * 0.16f, h * 0.075f);
			gaugeLeftCx = w * 0.32f;
			gaugeRightCx = w * 0.68f;
			gaugeCy = h * 0.47f;
			gaugeLabelY = h * 0.385f;
			gaugeValueY = h * 0.535f;
			barLeft = w * 0.36f;
			barRight = w * 0.62f;
			barTextLeft = w * 0.345f;
			barTextRight = w * 0.645f;
			coolantBarY = h * 0.625f;
			batteryBarY = h * 0.695f;
			separatorY = h * 0.775f;
			bottomRowY = h * 0.885f;
		}
	}

	@Override
	protected boolean refreshValues(long now)
	{
		speedNow = value(TripStore.PID_SPEED, now);
		rpmNow = value(TripStore.PID_RPM, now);
		double throttle = value(TripStore.PID_TP, now);
		double load = value(LOAD_PID, now);
		double coolant = value(TripStore.PID_COOLANT, now);
		double battery = value(BATTERY_PID, now);

		boolean changed = false;
		if (speedText.set(speedNow, 0))
		{
			changed = true;
			fillLabels(speedLabels, speedNow);
		}
		if (rpmText.set(rpmNow, 0))
		{
			changed = true;
			fillLabels(rpmLabels, rpmNow);
		}
		if (throttleText.set(throttle, 0))
		{
			throttleCell = percentText(throttleText.text);
			changed = true;
		}
		if (loadText.set(load, 0))
		{
			loadCell = percentText(loadText.text);
			changed = true;
		}
		if (coolantText.set(coolant, 0))
		{
			coolantCell = withUnit(coolantText.text, R.string.cockpit_celsius);
			changed = true;
		}
		if (batteryText.set(battery, 1))
		{
			batteryCell = withUnit(batteryText.text, R.string.cockpit_volt);
			changed = true;
		}
		// a first measurement also has to put the tape numbers in place
		if (speedLabels.geometry != pixelsPerLabel)
		{
			fillLabels(speedLabels, speedNow);
			fillLabels(rpmLabels, rpmNow);
			changed = true;
		}
		if (distanceText.set(trip.distanceKm, 1))
		{
			distanceCell = withUnit(distanceText.text, R.string.cockpit_km);
			changed = true;
		}
		if (fuelText.set(trip.fuelLitres, 1))
		{
			fuelCell = withUnit(fuelText.text, R.string.cockpit_litre);
			changed = true;
		}

		FuelDisplay.Reading consumption = FuelDisplay.consumption(trip.litresPer100Km,
			trip.litresPerHour, speedNow, trip.fuelCut);
		changed |= consumptionText.set(consumption.value, 1);
		String label = getContext().getString(consumption.perHour
			? R.string.cockpit_per_hour : R.string.cockpit_per_100km);
		if (!label.equals(consumptionLabel))
		{
			consumptionLabel = label;
			changed = true;
		}
		return changed;
	}

	private String percentText(String number)
	{
		return CockpitText.MISSING.equals(number) ? number : number + "%";
	}

	/** rebuild the numbers beside a tape, for the current reading and size */
	private void fillLabels(TapeLabels labels, double middle)
	{
		labels.middle = Double.isNaN(middle) ? 0.0 : middle;
		labels.geometry = pixelsPerLabel;
		TapeScale tape = new TapeScale(labels.step, pixelsPerLabel);
		int count = 0;
		double first = Math.ceil((labels.middle - tape.labelsInHalf(tapeHalfHeight) * labels.step)
			/ labels.step) * labels.step;
		labels.first = first;
		for (int i = 0; i <= tape.labelsInHalf(tapeHalfHeight) * 2 + 1
			&& count < labels.texts.length; i++)
		{
			double value = first + i * labels.step;
			if (value < 0.0)
			{
				continue;
			}
			labels.texts[count++] = CockpitText.number(value, 0);
		}
		labels.count = count;
	}

	@Override
	protected void onDraw(Canvas canvas)
	{
		canvas.drawColor(COLOR_BACKGROUND);

		paintText(tapeHalfWidth * 0.20f, COLOR_TEXT, false);
		canvas.drawText(getContext().getString(R.string.cockpit_kmh), speedTapeX, headerY, text);
		canvas.drawText(getContext().getString(R.string.cockpit_rpm), rpmTapeX, headerY, text);

		drawTape(canvas, speedTapeX, true, speedLabels, speedText.text);
		drawTape(canvas, rpmTapeX, false, rpmLabels, rpmText.text);

		drawArcGauge(canvas, gaugeLeftCx, gaugeCy, gaugeRadius, throttleText.shown,
			throttleCell, getContext().getString(R.string.cockpit_throttle_open));
		drawArcGauge(canvas, gaugeRightCx, gaugeCy, gaugeRadius, loadText.shown,
			loadCell, getContext().getString(R.string.cockpit_engine_load));

		drawBar(canvas, coolantBarY, coolantText.shown, COOLANT_MIN_C, COOLANT_MAX_C,
			coolantCell, getContext().getString(R.string.cockpit_coolant),
			COLOR_BAR_NEUTRAL_A);
		drawBar(canvas, batteryBarY, batteryText.shown, BATTERY_MIN_V, BATTERY_MAX_V,
			batteryCell, getContext().getString(R.string.cockpit_battery),
			COLOR_BAR_NEUTRAL_B);

		stroke.setColor(COLOR_FACE);
		stroke.setStrokeWidth(dp(1.4f));
		canvas.drawLine(dp(8f), separatorY, getWidth() - dp(8f), separatorY, stroke);

		drawBottomRow(canvas);
		drawDisconnected(canvas, getWidth() / 2f, getHeight() / 2f);
		drawDemoLabel(canvas, getWidth() - dp(12f), dp(20f));
	}

	/**
	 * A scrolling tape with a fixed box in the middle.
	 *
	 * @param left true for the tape whose numbers sit on the left of the ticks
	 */
	private void drawTape(Canvas canvas, float x, boolean left, TapeLabels labels, String valueText)
	{
		shape.set(x - tapeHalfWidth, tapeCenterY - tapeHalfHeight,
			x + tapeHalfWidth, tapeCenterY + tapeHalfHeight);
		fill.setColor(COLOR_FACE);
		canvas.drawRoundRect(shape, dp(4f), dp(4f), fill);

		TapeScale tape = new TapeScale(labels.step, pixelsPerLabel);
		float labelSize = tapeHalfWidth * 0.20f;
		float tickLength = tapeHalfWidth * 0.10f;
		float innerEdge = left ? x + tapeHalfWidth : x - tapeHalfWidth;
		float tickEnd = left ? innerEdge - tickLength : innerEdge + tickLength;
		for (int i = 0; i < labels.count; i++)
		{
			double label = labels.first + i * labels.step;
			float y = tapeCenterY - tape.offsetFor(label, labels.middle);
			if (y < tapeCenterY - tapeHalfHeight + labelSize
				|| y > tapeCenterY + tapeHalfHeight - labelSize * 0.4f)
			{
				continue;
			}
			stroke.setColor(COLOR_RIM);
			stroke.setStrokeWidth(dp(1.6f));
			canvas.drawLine(innerEdge, y, tickEnd, y, stroke);
			paintText(labelSize, COLOR_TEXT, false);
			text.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
			float textX = left ? innerEdge - tickLength - labelSize * 0.35f
				: innerEdge + tickLength + labelSize * 0.35f;
			canvas.drawText(labels.texts[i], textX, y + labelSize * 0.36f, text);
			text.setTextAlign(Paint.Align.CENTER);
		}

		// the fixed box with the live value, in green
		float boxHalfHeight = tapeHalfHeight * 0.26f;
		shapeInner.set(x - tapeHalfWidth - dp(4f), tapeCenterY - boxHalfHeight,
			x + tapeHalfWidth + dp(4f), tapeCenterY + boxHalfHeight);
		fill.setColor(COLOR_BACKGROUND);
		canvas.drawRect(shapeInner, fill);
		stroke.setColor(COLOR_RIM_LIGHT);
		stroke.setStrokeWidth(dp(2f));
		canvas.drawRect(shapeInner, stroke);
		paintText(boxHalfHeight * 1.05f, COLOR_GREEN, true);
		canvas.drawText(valueText, x, tapeCenterY + boxHalfHeight * 0.38f, text);
	}

	/** an arc gauge, open at the bottom, filled from its left end to the value */
	private void drawArcGauge(Canvas canvas, float cx, float cy, float radius, double percent,
	                          String percentText, String label)
	{
		stroke.setStrokeWidth(radius * 0.11f);
		stroke.setColor(COLOR_RIM);
		shape.set(cx - radius, cy - radius, cx + radius, cy + radius);
		canvas.drawArc(shape, ARC_START, ARC_SWEEP, false, stroke);
		if (!Double.isNaN(percent))
		{
			float fraction = (float) Math.max(0.0, Math.min(1.0, percent / 100.0));
			stroke.setColor(COLOR_GREEN);
			canvas.drawArc(shape, ARC_START, ARC_SWEEP * fraction, false, stroke);
			// the white needle from the middle to the arc
			float angle = ARC_START + ARC_SWEEP * fraction;
			stroke.setColor(COLOR_TEXT);
			stroke.setStrokeWidth(radius * 0.045f);
			canvas.drawLine(cx, cy,
				cx + (float) Math.cos(Math.toRadians(angle)) * radius * 0.98f,
				cy + (float) Math.sin(Math.toRadians(angle)) * radius * 0.98f, stroke);
		}
		paintText(radius * 0.20f, COLOR_TEXT_DIM, false);
		canvas.drawText(label, cx, gaugeLabelY, text);
		paintText(radius * 0.30f, COLOR_TEXT, true);
		canvas.drawText(percentText, cx, gaugeValueY, text);
	}

	/** a thin bar: the value at its left, the name at its right, a marker on the value */
	private void drawBar(Canvas canvas, float y, double value, double min, double max,
	                     String valueText, String label, int color)
	{
		float height = dp(9f);
		shape.set(barLeft, y - height / 2f, barRight, y + height / 2f);
		fill.setColor(COLOR_FACE);
		canvas.drawRect(shape, fill);

		float fraction = 0f;
		if (!Double.isNaN(value))
		{
			fraction = (float) ((value - min) / (max - min));
			fraction = Math.max(0f, Math.min(1f, fraction));
			if (fraction > 0f)
			{
				fill.setColor(color);
				shapeInner.set(barLeft, y - height / 2f, barLeft + (barRight - barLeft) * fraction,
					y + height / 2f);
				canvas.drawRect(shapeInner, fill);
			}
			// a small triangle under the bar at the value
			float markerX = barLeft + (barRight - barLeft) * fraction;
			float markerSize = height * 0.75f;
			stroke.setColor(COLOR_TEXT);
			stroke.setStrokeWidth(dp(1.6f));
			canvas.drawLine(markerX - markerSize, y + height * 1.1f, markerX + markerSize,
				y + height * 1.1f, stroke);
			canvas.drawLine(markerX - markerSize, y + height * 1.1f, markerX,
				y + height * 2.0f, stroke);
			canvas.drawLine(markerX + markerSize, y + height * 1.1f, markerX,
				y + height * 2.0f, stroke);
		}

		paintText(sp(14f), COLOR_TEXT, true);
		text.setTextAlign(Paint.Align.RIGHT);
		canvas.drawText(valueText, barTextLeft, y + sp(5f), text);
		text.setTextAlign(Paint.Align.LEFT);
		paintText(sp(12f), COLOR_TEXT_DIM, false);
		canvas.drawText(label, barTextRight, y + sp(4f), text);
		text.setTextAlign(Paint.Align.CENTER);
	}

	private void drawBottomRow(Canvas canvas)
	{
		float width = getWidth();
		drawLabeledCell(canvas, width * 0.25f, bottomRowY,
			getContext().getString(R.string.cockpit_trip), distanceCell);
		drawLabeledCell(canvas, width * 0.45f, bottomRowY,
			getContext().getString(R.string.cockpit_fuel_used), fuelCell);
		drawLabeledCell(canvas, width * 0.65f, bottomRowY, consumptionLabel,
			consumptionText.text);
		drawRecordingMarkAtEnd(canvas, width - dp(14f), bottomRowY - sp(4f), dp(6f));
	}
}
