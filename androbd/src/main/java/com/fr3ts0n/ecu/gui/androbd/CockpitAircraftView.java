/*
 * Yaris Monitor - cockpit page D, the aircraft
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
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

	private final FuelDisplay.Meter fuelMeter = new FuelDisplay.Meter();

	private final TapeLabels speedLabels = new TapeLabels(10.0);
	private final TapeLabels rpmLabels = new TapeLabels(500.0);

	private String consumptionLabel = "";
	private String distanceCell = CockpitText.MISSING;
	private String fuelCell = CockpitText.MISSING;
	private String consumptionCell = CockpitText.MISSING;
	private String coolantCell = CockpitText.MISSING;
	private String batteryCell = CockpitText.MISSING;
	private String throttleCell = CockpitText.MISSING;
	private String loadCell = CockpitText.MISSING;

	private double speedNow = Double.NaN;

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
		pageBoldTypeface = Fonts.b612Bold(getContext());
	}

	@Override
	protected void loadLabels()
	{
		labels.kmh = getContext().getString(R.string.cockpit_kmh);
		labels.rpm = getContext().getString(R.string.cockpit_rpm);
		labels.throttleOpen = getContext().getString(R.string.cockpit_throttle_open);
		labels.engineLoad = getContext().getString(R.string.cockpit_engine_load);
		labels.coolant = getContext().getString(R.string.cockpit_coolant);
		labels.battery = getContext().getString(R.string.cockpit_battery);
		labels.trip = getContext().getString(R.string.cockpit_trip);
		labels.fuelUsed = getContext().getString(R.string.cockpit_fuel_used);
		labels.per100km = getContext().getString(R.string.cockpit_per_100km);
		labels.perHour = getContext().getString(R.string.cockpit_per_hour);
		labels.volt = getContext().getString(R.string.cockpit_volt);
		labels.celsius = getContext().getString(R.string.cockpit_celsius);
		labels.km = getContext().getString(R.string.cockpit_km);
		labels.litre = getContext().getString(R.string.cockpit_litre);
		labels.recording = getContext().getString(R.string.cockpit_recording);
		labels.demo = getContext().getString(R.string.cockpit_demo);
		labels.notConnected = getContext().getString(R.string.cockpit_not_connected);
		labels.reconnecting = getContext().getString(R.string.cockpit_reconnecting);
		labels.connecting = getContext().getString(R.string.cockpit_connecting_car);
		// in landscape this page keeps a free band between its two tapes, and the
		// message belongs there rather than over the speed tape
		messageBetweenTapes = true;
		consumptionLabel = labels.per100km;
	}

	@Override
	protected void buildLayout(float w, float h)
	{
		geometry = CockpitGeometry.aircraft(w, h, labels, textMeasure,
			getResources().getDisplayMetrics().density);
		speedLabels.geometry = -1f;
		rpmLabels.geometry = -1f;
	}

	@Override
	protected boolean refreshValues(long now)
	{
		speedNow = value(TripStore.PID_SPEED, now);
		double rpm = value(TripStore.PID_RPM, now);
		double throttle = value(TripStore.PID_TP, now);
		double load = value(LOAD_PID, now);
		double coolant = value(TripStore.PID_COOLANT, now);
		double battery = value(BATTERY_PID, now);
		double maf = value(TripStore.PID_MAF, now);

		boolean changed = false;
		if (speedText.set(speedNow, 0))
		{
			changed = true;
			fillLabels(speedLabels, speedNow);
		}
		if (rpmText.set(rpm, 0))
		{
			changed = true;
			fillLabels(rpmLabels, rpm);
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
			coolantCell = withUnit(coolantText.text, labels.celsius);
			changed = true;
		}
		if (batteryText.set(battery, 1))
		{
			batteryCell = withUnit(batteryText.text, labels.volt);
			changed = true;
		}
		if (distanceText.set(trip.distanceKm, 1))
		{
			distanceCell = withUnit(distanceText.text, labels.km);
			changed = true;
		}
		if (fuelText.set(trip.fuelLitres, 1))
		{
			fuelCell = withUnit(fuelText.text, labels.litre);
			changed = true;
		}
		if (disconnected)
		{
			fuelMeter.reset();
			if (consumptionText.set(Double.NaN, 1))
			{
				consumptionCell = consumptionText.text;
				changed = true;
			}
		}
		else
		{
			fuelMeter.add(now, Double.isNaN(maf) ? Double.NaN : FuelCalc.litresPerHour(maf),
				speedNow);
			FuelDisplay.Reading reading = fuelMeter.current(now, trip.fuelCut);
			if (consumptionText.set(reading.value, 1))
			{
				consumptionCell = consumptionText.text;
				changed = true;
			}
			String label = reading.perHour ? labels.perHour : labels.per100km;
			if (!label.equals(consumptionLabel))
			{
				consumptionLabel = label;
				changed = true;
			}
		}
		// a first measurement also has to put the tape numbers in place
		if (geometry != null && speedLabels.geometry != geometry.speedPixelsPerLabel)
		{
			fillLabels(speedLabels, speedNow);
			fillLabels(rpmLabels, rpm);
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
		if (geometry == null)
		{
			return;
		}
		labels.middle = Double.isNaN(middle) ? 0.0 : middle;
		labels.geometry = geometry.speedPixelsPerLabel;
		float half = (geometry.tapeBottom - geometry.tapeTop) / 2f;
		TapeScale tape = new TapeScale(labels.step, geometry.speedPixelsPerLabel);
		int half_count = tape.labelsInHalf(half);
		double first = Math.ceil((labels.middle - half_count * labels.step) / labels.step)
			* labels.step;
		labels.first = first;
		int count = 0;
		for (int i = 0; i <= half_count * 2 + 1 && count < labels.texts.length; i++)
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
	protected String cellValueText(int index)
	{
		switch (index)
		{
			case 0:
				return distanceCell;
			case 1:
				return fuelCell;
			default:
				return consumptionCell;
		}
	}

	/** the third cell's label is its unit, which changes with the speed */
	@Override
	protected void drawCells(Canvas canvas)
	{
		if (geometry == null)
		{
			return;
		}
		geometry.cellLabel[2] = consumptionLabel;
		super.drawCells(canvas);
	}

	@Override
	protected void onDraw(Canvas canvas)
	{
		if (geometry == null)
		{
			return;
		}
		canvas.drawColor(COLOR_BACKGROUND);

		paintText(geometry.tapeHeaderSize, COLOR_TEXT, false);
		canvas.drawText(labels.kmh, geometry.speedTapeCx(), geometry.tapeHeaderY, text);
		canvas.drawText(labels.rpm, geometry.rpmTapeCx(), geometry.tapeHeaderY, text);

		drawTape(canvas, geometry.speedTapeLeft, geometry.speedTapeRight, true, speedLabels,
			speedText.text, geometry.speedTapeValueSize);
		drawTape(canvas, geometry.rpmTapeLeft, geometry.rpmTapeRight, false, rpmLabels,
			rpmText.text, geometry.rpmTapeValueSize);

		drawArcGauge(canvas, geometry.gaugeLeftCx, geometry.gaugeCy, throttleText.shown,
			throttleCell, labels.throttleOpen);
		drawArcGauge(canvas, geometry.gaugeRightCx, geometry.gaugeCy, loadText.shown,
			loadCell, labels.engineLoad);

		drawBar(canvas, geometry.coolantBarY, coolantText.shown, COOLANT_MIN_C, COOLANT_MAX_C,
			coolantCell, labels.coolant, COLOR_BAR_NEUTRAL_A);
		drawBar(canvas, geometry.batteryBarY, batteryText.shown, BATTERY_MIN_V, BATTERY_MAX_V,
			batteryCell, labels.battery, COLOR_BAR_NEUTRAL_B);

		stroke.setColor(COLOR_FACE);
		stroke.setStrokeWidth(dp(1.4f));
		canvas.drawLine(dp(8f), geometry.separatorY, getWidth() - dp(8f), geometry.separatorY,
			stroke);

		drawCells(canvas);
		drawRecordingMark(canvas);
		drawDisconnected(canvas);
		drawReconnecting(canvas);
		drawDemoLabel(canvas);
	}

	/**
	 * A scrolling tape with a fixed box in the middle.
	 *
	 * @param left true for the tape whose numbers sit on the left of the ticks
	 */
	private void drawTape(Canvas canvas, float left, float right, boolean numbersLeft,
	                      TapeLabels labels, String valueText, float valueSize)
	{
		// the tape background
		shape.set(left, geometry.tapeTop, right, geometry.tapeBottom);
		fill.setShader(null);
		fill.setColor(COLOR_TAPE);
		canvas.drawRoundRect(shape, dp(3f), dp(3f), fill);

		// without a reading the tape stays empty: old numbers beside a "--" would
		// claim a speed the app does not have
		boolean live = valueText != null && !CockpitText.MISSING.equals(valueText);
		TapeScale tape = new TapeScale(labels.step, geometry.speedPixelsPerLabel);
		float centerY = (geometry.tapeTop + geometry.tapeBottom) / 2f;
		float half = (geometry.tapeBottom - geometry.tapeTop) / 2f;
		float numberSize = geometry.tapeNumberSize;
		float tickLength = (right - left) * 0.10f;
		float innerEdge = numbersLeft ? right : left;
		float tickEnd = numbersLeft ? innerEdge - tickLength : innerEdge + tickLength;
		for (int i = 0; live && i < labels.count; i++)
		{
			double label = labels.first + i * labels.step;
			float y = centerY - tape.offsetFor(label, labels.middle);
			if (y < centerY - half + numberSize || y > centerY + half - numberSize * 0.4f)
			{
				continue;
			}
			stroke.setColor(COLOR_RIM);
			stroke.setStrokeWidth(dp(1.4f));
			canvas.drawLine(innerEdge, y, tickEnd, y, stroke);
			paintText(numberSize, COLOR_TEXT, false);
			text.setTextAlign(numbersLeft ? Paint.Align.RIGHT : Paint.Align.LEFT);
			float textX = numbersLeft ? innerEdge - tickLength - numberSize * 0.3f
				: innerEdge + tickLength + numberSize * 0.3f;
			canvas.drawText(labels.texts[i], textX, y + numberSize * 0.36f, text);
			text.setTextAlign(Paint.Align.CENTER);
		}

		// the fixed box with the live value, in green and bold
		float boxHalf = valueSize * 0.72f;
		shapeInner.set(left, centerY - boxHalf, right, centerY + boxHalf);
		fill.setColor(COLOR_BACKGROUND);
		canvas.drawRect(shapeInner, fill);
		stroke.setColor(COLOR_RIM_LIGHT);
		stroke.setStrokeWidth(dp(2f));
		canvas.drawRect(shapeInner, stroke);
		paintText(valueSize, COLOR_GREEN, true);
		canvas.drawText(valueText, (left + right) / 2f, centerY + valueSize * 0.36f, text);
	}

	/** an arc gauge, open at the bottom, filled from its left end to the value */
	private void drawArcGauge(Canvas canvas, float cx, float cy, double percent, String percentText,
	                          String label)
	{
		float radius = geometry.gaugeRadius;
		stroke.setStrokeWidth(radius * 0.11f);
		stroke.setColor(COLOR_RIM);
		shape.set(cx - radius, cy - radius, cx + radius, cy + radius);
		canvas.drawArc(shape, ARC_START, ARC_SWEEP, false, stroke);
		if (!Double.isNaN(percent))
		{
			float fraction = (float) Math.max(0.0, Math.min(1.0, percent / 100.0));
			stroke.setColor(COLOR_GREEN);
			canvas.drawArc(shape, ARC_START, ARC_SWEEP * fraction, false, stroke);
			float angle = ARC_START + ARC_SWEEP * fraction;
			stroke.setColor(COLOR_TEXT);
			stroke.setStrokeWidth(radius * 0.045f);
			canvas.drawLine(cx, cy,
				cx + (float) Math.cos(Math.toRadians(angle)) * radius * 0.98f,
				cy + (float) Math.sin(Math.toRadians(angle)) * radius * 0.98f, stroke);
		}
		paintText(geometry.gaugeLabelSize, COLOR_TEXT_DIM, false);
		canvas.drawText(label, cx, geometry.gaugeLabelY, text);
		paintText(geometry.gaugeValueSize, COLOR_TEXT, true);
		canvas.drawText(percentText, cx, geometry.gaugeValueY, text);
	}

	/** a thin bar: the value at its left, the name at its right, a marker on the value */
	private void drawBar(Canvas canvas, float y, double value, double min, double max,
	                     String valueText, String label, int color)
	{
		float height = dp(9f);
		shape.set(geometry.barLeft, y - height / 2f, geometry.barRight, y + height / 2f);
		fill.setColor(COLOR_FACE);
		canvas.drawRect(shape, fill);

		if (!Double.isNaN(value))
		{
			float fraction = (float) ((value - min) / (max - min));
			fraction = Math.max(0f, Math.min(1f, fraction));
			if (fraction > 0f)
			{
				fill.setColor(color);
				shapeInner.set(geometry.barLeft, y - height / 2f,
					geometry.barLeft + (geometry.barRight - geometry.barLeft) * fraction,
					y + height / 2f);
				canvas.drawRect(shapeInner, fill);
			}
			// a small marker under the bar at the value
			float markerX = geometry.barLeft
				+ (geometry.barRight - geometry.barLeft) * fraction;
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

		paintText(geometry.barValueSize, COLOR_TEXT, true);
		text.setTextAlign(Paint.Align.RIGHT);
		canvas.drawText(valueText, geometry.barValueLeft, y + geometry.barValueSize * 0.36f, text);
		text.setTextAlign(Paint.Align.LEFT);
		paintText(geometry.barLabelSize, COLOR_TEXT_DIM, false);
		canvas.drawText(label, geometry.barLabelLeft, y + geometry.barLabelSize * 0.36f, text);
		text.setTextAlign(Paint.Align.CENTER);
	}
}
