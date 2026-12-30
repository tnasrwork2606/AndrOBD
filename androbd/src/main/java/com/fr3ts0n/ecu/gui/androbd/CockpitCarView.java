/*
 * Yaris Monitor - cockpit page C, the luxury car
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;

/**
 * Two round dials with a metal rim and a dark face, a thin throttle track
 * between them, and one row of numbers under them. The page only reads: nothing
 * here sends a request or changes a service.
 */
public final class CockpitCarView extends CockpitViewBase
{
	/** speed dial range */
	public static final double SPEED_MAX_KMH = 220.0;
	/** rpm dial range, in thousands of rpm on the face */
	public static final double RPM_MAX_THOUSAND = 7.0;
	/** the battery voltage PID, in the slow group */
	private static final int BATTERY_PID = 0x42;

	private static final int FACE_MIDDLE = 0xFF1C2128;
	private static final int FACE_EDGE = 0xFF0A0D11;
	private static final int[] RIM_COLOURS = {0xFFE8EBEF, 0xFF9AA0A6, 0xFF4A4F57,
		0xFF9AA0A6, 0xFFE8EBEF};

	private final GaugeScale speedScale = new GaugeScale(0.0, SPEED_MAX_KMH);
	private final GaugeScale rpmScale = new GaugeScale(0.0, RPM_MAX_THOUSAND);
	private final FuelDisplay.Meter fuelMeter = new FuelDisplay.Meter();

	private final Field speedText = new Field();
	private final Field rpmText = new Field();
	private final Field throttleText = new Field();
	private final Field batteryText = new Field();
	private final Field distanceText = new Field();
	private final Field fuelText = new Field();
	private final Field consumptionText = new Field();
	private final Field coolantText = new Field();

	private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint innerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Path needlePath = new Path();

	private Shader speedFace;
	private Shader speedRim;
	private Shader speedInnerRim;
	private Shader rpmFace;
	private Shader rpmRim;
	private Shader rpmInnerRim;

	private String consumptionLabel = "";
	private String consumptionCell = CockpitText.MISSING;
	private String batteryCell = CockpitText.MISSING;
	private String distanceCell = CockpitText.MISSING;
	private String fuelCell = CockpitText.MISSING;
	private String coolantCell = CockpitText.MISSING;
	private String throttleCell = CockpitText.MISSING;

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
		facePaint.setStyle(Paint.Style.FILL);
		rimPaint.setStyle(Paint.Style.STROKE);
		innerRimPaint.setStyle(Paint.Style.STROKE);
	}

	/** @param rpm the red zone setting, 0 for off */
	public void setRedZone(int rpm)
	{
		redZoneRpm = RedZone.normalize(rpm);
		invalidate();
	}

	@Override
	protected void loadLabels()
	{
		labels.kmh = getContext().getString(R.string.cockpit_kmh);
		labels.rpm = getContext().getString(R.string.cockpit_rpm);
		labels.throttle = getContext().getString(R.string.cockpit_throttle);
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
		labels.carNotReady = getContext().getString(R.string.yaris_car_not_ready);
		consumptionLabel = labels.per100km;
	}

	@Override
	protected void buildLayout(float w, float h)
	{
		geometry = CockpitGeometry.car(w, h, labels, textMeasure,
			getResources().getDisplayMetrics().density);
		float r = geometry.dialRadius;
		speedFace = new RadialGradient(geometry.speedCx, geometry.speedCy, r,
			FACE_MIDDLE, FACE_EDGE, Shader.TileMode.CLAMP);
		rpmFace = new RadialGradient(geometry.rpmCx, geometry.rpmCy, r,
			FACE_MIDDLE, FACE_EDGE, Shader.TileMode.CLAMP);
		speedRim = new LinearGradient(geometry.speedCx - r, geometry.speedCy - r,
			geometry.speedCx + r, geometry.speedCy + r, RIM_COLOURS, null,
			Shader.TileMode.CLAMP);
		rpmRim = new LinearGradient(geometry.rpmCx - r, geometry.rpmCy - r,
			geometry.rpmCx + r, geometry.rpmCy + r, RIM_COLOURS, null, Shader.TileMode.CLAMP);
		float inner = geometry.innerRadius;
		speedInnerRim = new LinearGradient(geometry.speedCx - inner, geometry.speedCy - inner,
			geometry.speedCx + inner, geometry.speedCy + inner, RIM_COLOURS, null,
			Shader.TileMode.CLAMP);
		rpmInnerRim = new LinearGradient(geometry.rpmCx - inner, geometry.rpmCy - inner,
			geometry.rpmCx + inner, geometry.rpmCy + inner, RIM_COLOURS, null,
			Shader.TileMode.CLAMP);
		// the needle is built once, pointing right, and drawn rotated
		float baseHalf = r * 0.030f;
		float start = geometry.innerRadius + r * 0.02f;
		float tip = r - geometry.rimWidth * 1.6f;
		needlePath.reset();
		needlePath.moveTo(start, -baseHalf);
		needlePath.lineTo(tip, 0f);
		needlePath.lineTo(start, baseHalf);
		needlePath.close();
	}

	@Override
	protected boolean refreshValues(long now)
	{
		double speed = value(TripStore.PID_SPEED, now);
		double rpm = value(TripStore.PID_RPM, now);
		double throttle = value(TripStore.PID_TP, now);
		double coolant = value(TripStore.PID_COOLANT, now);
		double battery = value(BATTERY_PID, now);
		double maf = value(TripStore.PID_MAF, now);

		boolean changed = false;
		changed |= speedText.set(speed, 0);
		changed |= rpmText.set(rpm, 0);
		if (throttleText.set(throttle, 0))
		{
			throttleCell = CockpitText.MISSING.equals(throttleText.text)
				? throttleText.text : throttleText.text + " %";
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

		// the consumption is the current burn, smoothed, not the trip average;
		// with no connection nothing is known, so it is missing at once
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
			fuelMeter.add(now, Double.isNaN(maf) ? Double.NaN : FuelCalc.litresPerHour(maf), speed);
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

		// a new reading moves the needle; the move never lasts longer than a
		// third of a second and never passes the reading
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
	protected String cellValueText(int index)
	{
		switch (index)
		{
			case 0:
				return batteryCell;
			case 1:
				return distanceCell;
			case 2:
				return fuelCell;
			case 3:
				return consumptionCell;
			default:
				return coolantCell;
		}
	}

	/** the label of the fourth cell is its unit, which changes with the speed */
	@Override
	protected void drawCells(Canvas canvas)
	{
		if (geometry == null)
		{
			return;
		}
		geometry.cellLabel[3] = consumptionLabel;
		super.drawCells(canvas);
	}

	@Override
	protected void onDraw(Canvas canvas)
	{
		if (geometry == null)
		{
			return;
		}
		long now = SystemClock.elapsedRealtime();
		canvas.drawColor(COLOR_BACKGROUND);

		// a dial without a reading shows no needle at all: a needle at its rest
		// angle reads as a speed and an engine speed the car never sent
		drawDial(canvas, geometry.speedCx, geometry.speedCy, speedScale, speedFace, speedRim,
			speedInnerRim, 20.0, 10.0, currentSpeedAngle(now), speedText.text, labels.kmh,
			geometry.speedValueSize, false, !Double.isNaN(speedText.shown));

		drawDial(canvas, geometry.rpmCx, geometry.rpmCy, rpmScale, rpmFace, rpmRim,
			rpmInnerRim, 1.0, 0.25, currentRpmAngle(now), rpmText.text, labels.rpm,
			geometry.rpmValueSize, true, !Double.isNaN(rpmText.shown));

		drawThrottle(canvas);
		drawCells(canvas);
		drawRecordingMark(canvas);
		drawDisconnected(canvas);
		drawReconnecting(canvas);
		drawDemoLabel(canvas);
	}

	private void drawDial(Canvas canvas, float cx, float cy, GaugeScale scale, Shader face,
	                      Shader rim, Shader innerRim, double labelStep, double tickStep,
	                      float needleAngle, String valueText, String unitText,
	                      float valueSize, boolean redZone, boolean hasValue)
	{
		float radius = geometry.dialRadius;
		// the face: lighter in the middle
		facePaint.setShader(face);
		canvas.drawCircle(cx, cy, radius, facePaint);
		facePaint.setShader(null);
		// the metal rim
		rimPaint.setShader(rim);
		rimPaint.setStrokeWidth(geometry.rimWidth);
		canvas.drawCircle(cx, cy, radius - geometry.rimWidth / 2f, rimPaint);

		boolean redActive = redZone && RedZone.isActive(redZoneRpm);
		double redFrom = redActive ? RedZone.startRpm(redZoneRpm) / 1000.0 : 0.0;
		float rimRadius = radius - geometry.rimWidth * 1.6f;

		// the champagne trail on the outer edge, from rest to the needle
		if (hasValue)
		{
			stroke.setShader(null);
			stroke.setColor(COLOR_CHAMPAGNE);
			stroke.setStrokeWidth(radius * 0.022f);
			float trailRadius = radius - geometry.rimWidth * 2.4f;
			shape.set(cx - trailRadius, cy - trailRadius, cx + trailRadius, cy + trailRadius);
			canvas.drawArc(shape, scale.restAngle(), needleAngle - scale.restAngle(), false, stroke);
		}

		// ticks and numbers; inside the red zone they are red
		int labels = (int) Math.round((scale.getMax() - scale.getMin()) / labelStep);
		int ticks = (int) Math.round((scale.getMax() - scale.getMin()) / tickStep);
		float numberSize = geometry.dialNumberSize;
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
				float labelRadius = inner - numberSize * 0.75f;
				float lx = cx + (float) Math.cos(Math.toRadians(angle)) * labelRadius;
				float ly = cy + (float) Math.sin(Math.toRadians(angle)) * labelRadius
					+ numberSize * 0.36f;
				paintText(numberSize, inRed ? COLOR_RECORDING : COLOR_TEXT, false);
				canvas.drawText(CockpitText.number(valueAtTick, 0), lx, ly, text);
			}
		}

		// the dark circle the digital value sits in, with its own metal rim
		float innerRadius = geometry.innerRadius;
		fill.setShader(null);
		fill.setColor(COLOR_BACKGROUND);
		canvas.drawCircle(cx, cy, innerRadius, fill);
		innerRimPaint.setShader(innerRim);
		innerRimPaint.setStrokeWidth(geometry.rimWidth * 0.8f);
		canvas.drawCircle(cx, cy, innerRadius, innerRimPaint);

		// the needle: a tapered shape that starts at the inner rim, only when there
		// is a reading for it to point at
		if (hasValue)
		{
			fill.setShader(null);
			fill.setColor(COLOR_NEEDLE);
			canvas.save();
			canvas.translate(cx, cy);
			canvas.rotate(needleAngle);
			canvas.drawPath(needlePath, fill);
			canvas.restore();
		}

		// the number in the middle: the speed is the largest text on the page
		paintText(valueSize, COLOR_TEXT, true);
		canvas.drawText(valueText, cx, cy + valueSize * 0.34f, text);
		paintText(geometry.dialUnitSize, COLOR_TEXT_DIM, false);
		canvas.drawText(unitText, cx, cy + valueSize * 0.34f + geometry.dialUnitSize * 1.6f, text);
	}

	private void drawThrottle(Canvas canvas)
	{
		float half = geometry.barWidth / 2f;
		shape.set(geometry.barX - half, geometry.barTop, geometry.barX + half, geometry.barBottom);
		fill.setShader(null);
		fill.setColor(COLOR_FACE);
		canvas.drawRoundRect(shape, half, half, fill);
		stroke.setColor(COLOR_RIM);
		stroke.setStrokeWidth(dp(1.2f));
		canvas.drawRoundRect(shape, half, half, stroke);

		double percent = throttleText.shown;
		if (!Double.isNaN(percent))
		{
			float filled = (float) Math.max(0.0, Math.min(1.0, percent / 100.0));
			float fillTop = geometry.barBottom
				- (geometry.barBottom - geometry.barTop) * filled;
			fill.setColor(COLOR_CHAMPAGNE);
			shapeInner.set(geometry.barX - half, fillTop, geometry.barX + half,
				geometry.barBottom);
			canvas.drawRoundRect(shapeInner, half, half, fill);
		}

		paintText(geometry.throttleTextSize, COLOR_TEXT, true);
		canvas.drawText(throttleCell, geometry.barX, geometry.throttlePercentY, text);
		paintText(geometry.throttleLabelSize, COLOR_TEXT_DIM, false);
		canvas.drawText(labels.throttle, geometry.barX, geometry.throttleLabelY, text);
	}
}
