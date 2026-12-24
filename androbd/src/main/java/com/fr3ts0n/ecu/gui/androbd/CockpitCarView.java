/*
 * Yaris Monitor - cockpit page C, the luxury car
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;

/**
 * Two round dials, a thin throttle track between them, and one row of numbers
 * under them. The page only reads: nothing here sends a request or changes a
 * service.
 */
public final class CockpitCarView extends CockpitViewBase
{
	/** speed dial range */
	public static final double SPEED_MAX_KMH = 220.0;
	/** rpm dial range, in thousands of rpm on the face */
	public static final double RPM_MAX_THOUSAND = 7.0;
	/** the battery voltage PID, in the slow group */
	private static final int BATTERY_PID = 0x42;

	private final GaugeScale speedScale = new GaugeScale(0.0, SPEED_MAX_KMH);
	private final GaugeScale rpmScale = new GaugeScale(0.0, RPM_MAX_THOUSAND);

	private final Field speedText = new Field();
	private final Field rpmText = new Field();
	private final Field throttleText = new Field();
	private final Field batteryText = new Field();
	private final Field distanceText = new Field();
	private final Field fuelText = new Field();
	private final Field consumptionText = new Field();
	private final Field coolantText = new Field();

	private String consumptionLabel = "";
	private String batteryCell = CockpitText.MISSING;
	private String distanceCell = CockpitText.MISSING;
	private String fuelCell = CockpitText.MISSING;
	private String coolantCell = CockpitText.MISSING;

	// geometry, worked out when the page is measured
	private float speedCx;
	private float speedCy;
	private float rpmCx;
	private float rpmCy;
	private float dialRadius;
	private float barX;
	private float barTop;
	private float barBottom;
	private float barWidth;
	private float throttlePercentY;
	private float throttleLabelY;
	private float bottomRowY;
	private float recordingDotY;

	// needle easing, per dial
	private float speedFrom;
	private float speedTo;
	private long speedEaseStart;
	private float rpmFrom;
	private float rpmTo;
	private long rpmEaseStart;

	private int redZoneRpm;

	public CockpitCarView(Context context)
	{
		super(context);
		initPage();
	}

	public CockpitCarView(Context context, AttributeSet attrs)
	{
		super(context, attrs);
		initPage();
	}

	private void initPage()
	{
		setPageTypeface(Fonts.jost(getContext()));
		consumptionLabel = getContext().getString(R.string.cockpit_per_100km);
	}

	/** @param rpm the red zone setting, 0 for off */
	public void setRedZone(int rpm)
	{
		redZoneRpm = RedZone.normalize(rpm);
		invalidate();
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh)
	{
		super.onSizeChanged(w, h, oldw, oldh);
		boolean landscape = w >= h;
		if (landscape)
		{
			dialRadius = Math.min(w * 0.215f, h * 0.335f);
			speedCx = w * 0.25f;
			rpmCx = w * 0.75f;
			speedCy = h * 0.45f;
			rpmCy = h * 0.45f;
			barX = w * 0.5f;
			barTop = h * 0.30f;
			barBottom = h * 0.575f;
			barWidth = Math.max(dp(9f), w * 0.010f);
			throttlePercentY = barTop - dp(12f);
			throttleLabelY = barBottom + dp(28f);
			bottomRowY = h - dp(22f);
			recordingDotY = dp(20f);
		}
		else
		{
			dialRadius = Math.min(w * 0.34f, h * 0.15f);
			speedCx = w * 0.42f;
			rpmCx = w * 0.42f;
			speedCy = h * 0.225f;
			rpmCy = h * 0.575f;
			barX = w * 0.85f;
			barTop = h * 0.13f;
			barBottom = h * 0.63f;
			barWidth = Math.max(dp(8f), w * 0.02f);
			throttlePercentY = barTop - dp(10f);
			throttleLabelY = barBottom + dp(24f);
			bottomRowY = h - dp(18f);
			recordingDotY = dp(18f);
		}
	}

	@Override
	protected boolean refreshValues(long now)
	{
		double speed = value(TripStore.PID_SPEED, now);
		double rpm = value(TripStore.PID_RPM, now);
		double throttle = value(TripStore.PID_TP, now);
		double coolant = value(TripStore.PID_COOLANT, now);
		double battery = value(BATTERY_PID, now);

		boolean changed = false;
		changed |= speedText.set(speed, 0);
		changed |= rpmText.set(rpm, 0);
		changed |= throttleText.set(throttle, 0);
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
			trip.litresPerHour, speed, trip.fuelCut);
		changed |= consumptionText.set(consumption.value, 1);
		String label = getContext().getString(consumption.perHour
			? R.string.cockpit_per_hour : R.string.cockpit_per_100km);
		if (!label.equals(consumptionLabel))
		{
			consumptionLabel = label;
			changed = true;
		}

		// a new reading moves the needle; the move itself never lasts longer
		// than a third of a second and never passes the reading
		float speedTarget = speedScale.angleFor(speed);
		if (Math.abs(speedTarget - speedTo) > 0.01f)
		{
			speedFrom = currentSpeedAngle(now);
			speedTo = speedTarget;
			speedEaseStart = now;
			changed = true;
		}
		float rpmTarget = rpmScale.angleFor(Double.isNaN(rpm) ? Double.NaN : rpm / 1000.0);
		if (Math.abs(rpmTarget - rpmTo) > 0.01f)
		{
			rpmFrom = currentRpmAngle(now);
			rpmTo = rpmTarget;
			rpmEaseStart = now;
			changed = true;
		}
		return changed;
	}

	private float currentSpeedAngle(long now)
	{
		return NeedleEase.angle(speedFrom, speedTo, now - speedEaseStart);
	}

	private float currentRpmAngle(long now)
	{
		return NeedleEase.angle(rpmFrom, rpmTo, now - rpmEaseStart);
	}

	@Override
	protected boolean isEasing(long now)
	{
		return NeedleEase.isRunning(now - speedEaseStart) || NeedleEase.isRunning(now - rpmEaseStart);
	}

	@Override
	protected void onDraw(Canvas canvas)
	{
		long now = System.currentTimeMillis();
		canvas.drawColor(COLOR_BACKGROUND);

		drawDial(canvas, speedCx, speedCy, dialRadius, speedScale, 20.0, 10.0,
			currentSpeedAngle(now), speedText.text, getContext().getString(R.string.cockpit_kmh),
			true, false);

		drawDial(canvas, rpmCx, rpmCy, dialRadius, rpmScale, 1.0, 0.25,
			currentRpmAngle(now), rpmText.text, getContext().getString(R.string.cockpit_rpm),
			false, true);

		drawThrottleBar(canvas);
		drawBottomRow(canvas);
		drawRecordingMarkAbove(canvas, getWidth() * 0.5f, recordingDotY, dp(6f));

		drawDisconnected(canvas, getWidth() / 2f, getHeight() / 2f);
		drawDemoLabel(canvas, getWidth() - dp(12f), dp(20f));
	}

	/**
	 * @param labelStep the value between two numbers
	 * @param tickStep the value between two small ticks
	 */
	private void drawDial(Canvas canvas, float cx, float cy, float radius, GaugeScale scale,
	                      double labelStep, double tickStep, float needleAngle,
	                      String value, String unit, boolean largest, boolean redZone)
	{
		// face and rim
		fill.setColor(COLOR_FACE);
		canvas.drawCircle(cx, cy, radius, fill);
		stroke.setColor(COLOR_RIM);
		stroke.setStrokeWidth(radius * 0.016f);
		canvas.drawCircle(cx, cy, radius, stroke);
		stroke.setColor(COLOR_RIM_LIGHT);
		stroke.setStrokeWidth(radius * 0.005f);
		canvas.drawCircle(cx, cy, radius - radius * 0.016f, stroke);

		boolean redActive = redZone && RedZone.isActive(redZoneRpm);
		double redFrom = redActive ? RedZone.startRpm(redZoneRpm) / 1000.0 : 0.0;
		float rimRadius = radius - radius * 0.04f;

		// the champagne trail on the outer edge, from the rest position to the needle
		stroke.setColor(COLOR_CHAMPAGNE);
		stroke.setStrokeWidth(radius * 0.022f);
		float trailRadius = radius - radius * 0.065f;
		shape.set(cx - trailRadius, cy - trailRadius, cx + trailRadius, cy + trailRadius);
		canvas.drawArc(shape, scale.restAngle(), needleAngle - scale.restAngle(), false, stroke);

		// ticks and numbers; inside the red zone they are red
		int labels = (int) Math.round((scale.getMax() - scale.getMin()) / labelStep);
		int ticks = (int) Math.round((scale.getMax() - scale.getMin()) / tickStep);
		float labelSize = radius * 0.095f;
		for (int i = 0; i <= ticks; i++)
		{
			double valueAtTick = scale.getMin() + i * tickStep;
			float angle = scale.angleFor(valueAtTick);
			boolean major = Math.abs(valueAtTick / labelStep - Math.round(valueAtTick / labelStep)) < 0.001;
			boolean inRed = redActive && valueAtTick >= redFrom;
			float outer = rimRadius - radius * 0.01f;
			float inner = outer - radius * (major ? 0.055f : 0.028f);
			stroke.setColor(inRed ? COLOR_RECORDING : (major ? COLOR_TEXT : COLOR_TEXT_DIM));
			stroke.setStrokeWidth(major ? radius * 0.012f : radius * 0.008f);
			canvas.drawLine(
				cx + (float) Math.cos(Math.toRadians(angle)) * inner,
				cy + (float) Math.sin(Math.toRadians(angle)) * inner,
				cx + (float) Math.cos(Math.toRadians(angle)) * outer,
				cy + (float) Math.sin(Math.toRadians(angle)) * outer, stroke);
			if (major && labels <= 12)
			{
				float labelRadius = inner - labelSize * 0.9f;
				float lx = cx + (float) Math.cos(Math.toRadians(angle)) * labelRadius;
				float ly = cy + (float) Math.sin(Math.toRadians(angle)) * labelRadius
					+ labelSize * 0.36f;
				paintText(labelSize, inRed ? COLOR_RECORDING : COLOR_TEXT, false);
				canvas.drawText(CockpitText.number(valueAtTick, 0), lx, ly, text);
			}
		}

		// the dark circle the digital value sits in
		float innerRadius = radius * 0.52f;
		fill.setColor(COLOR_BACKGROUND);
		canvas.drawCircle(cx, cy, innerRadius, fill);
		stroke.setColor(COLOR_FACE);
		stroke.setStrokeWidth(radius * 0.012f);
		canvas.drawCircle(cx, cy, innerRadius, stroke);

		// needle
		stroke.setColor(COLOR_NEEDLE);
		stroke.setStrokeWidth(radius * 0.022f);
		canvas.drawLine(
			cx + (float) Math.cos(Math.toRadians(needleAngle)) * innerRadius * 0.85f,
			cy + (float) Math.sin(Math.toRadians(needleAngle)) * innerRadius * 0.85f,
			cx + (float) Math.cos(Math.toRadians(needleAngle)) * rimRadius,
			cy + (float) Math.sin(Math.toRadians(needleAngle)) * rimRadius, stroke);

		// the number in the middle: the speed is the largest text on the page
		float valueSize = radius * (largest ? 0.30f : 0.235f);
		if (value.length() > 3)
		{
			valueSize = radius * 0.20f;
		}
		paintText(valueSize, COLOR_TEXT, true);
		canvas.drawText(value, cx, cy + valueSize * 0.34f, text);
		paintText(radius * 0.075f, COLOR_TEXT_DIM, false);
		canvas.drawText(unit, cx, cy + valueSize * 0.34f + radius * 0.115f, text);
	}

	private void drawThrottleBar(Canvas canvas)
	{
		float half = barWidth / 2f;
		shape.set(barX - half, barTop, barX + half, barBottom);
		fill.setColor(COLOR_FACE);
		canvas.drawRoundRect(shape, half, half, fill);
		stroke.setColor(COLOR_RIM);
		stroke.setStrokeWidth(dp(1.2f));
		canvas.drawRoundRect(shape, half, half, stroke);

		double percent = throttleText.shown;
		if (!Double.isNaN(percent))
		{
			float filled = (float) Math.max(0.0, Math.min(1.0, percent / 100.0));
			float fillTop = barBottom - (barBottom - barTop) * filled;
			fill.setColor(COLOR_CHAMPAGNE);
			shapeInner.set(barX - half, fillTop, barX + half, barBottom);
			canvas.drawRoundRect(shapeInner, half, half, fill);
		}

		paintText(sp(15f), COLOR_TEXT, true);
		canvas.drawText(throttleText.text + " %", barX, throttlePercentY, text);
		paintText(sp(12f), COLOR_TEXT_DIM, false);
		canvas.drawText(getContext().getString(R.string.cockpit_throttle), barX, throttleLabelY, text);
	}

	private void drawBottomRow(Canvas canvas)
	{
		float width = getWidth();
		float cell = width / 5f;
		float y = bottomRowY;
		drawLabeledCell(canvas, cell * 0.5f, y,
			getContext().getString(R.string.cockpit_battery), batteryCell);
		drawLabeledCell(canvas, cell * 1.5f, y,
			getContext().getString(R.string.cockpit_trip), distanceCell);
		drawLabeledCell(canvas, cell * 2.5f, y,
			getContext().getString(R.string.cockpit_fuel_used), fuelCell);
		drawLabeledCell(canvas, cell * 3.5f, y, consumptionLabel, consumptionText.text);
		drawLabeledCell(canvas, cell * 4.5f, y,
			getContext().getString(R.string.cockpit_coolant), coolantCell);
	}
}
