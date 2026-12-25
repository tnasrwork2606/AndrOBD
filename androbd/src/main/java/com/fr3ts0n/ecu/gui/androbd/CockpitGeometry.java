/*
 * Yaris Monitor - where everything on the cockpit pages goes
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.ArrayList;
import java.util.List;

/**
 * The layout of the two cockpit pages, worked out from the screen size only.
 * <p>
 * Sizes follow the dial radius or the screen height, so they do not depend on
 * the screen density, and nothing here touches Android: the pages draw what this
 * says, and the same arithmetic can be checked without a phone, with the real
 * font widths of the longest values a page can show.
 */
public final class CockpitGeometry
{
	/** the page C, the luxury car */
	public static final int PAGE_CAR = 0;
	/** the page D, the aircraft */
	public static final int PAGE_AIRCRAFT = 1;

	/** the longest values a page has to fit, used for the width checks */
	public static final String WIDEST_SPEED = "188";
	public static final String WIDEST_RPM = "6850";
	public static final String WIDEST_PERCENT = "100%";
	public static final String WIDEST_DISTANCE = "1234.5 km";
	public static final String WIDEST_FUEL = "88.8 L";
	public static final String WIDEST_COOLANT = "105 °C";
	public static final String WIDEST_VOLT = "13.8 V";
	public static final String WIDEST_CONSUMPTION = "88.8";

	/** measures a piece of text in pixels */
	public interface TextMeasure
	{
		/**
		 * @param text the text
		 * @param sizePx the text size in pixels
		 * @param bold true for the bold face
		 * @return the width in pixels
		 */
		float width(String text, float sizePx, boolean bold);
	}

	/** how the recording mark is laid out */
	public static final int RECORDING_ABOVE = 0;
	public static final int RECORDING_AT_END = 1;

	/** the most cells a bottom row has */
	public static final int MAX_CELLS = 6;

	public final int page;
	public final float w;
	public final float h;
	public final boolean landscape;

	// page C
	public float dialRadius;
	public float speedCx;
	public float speedCy;
	public float rpmCx;
	public float rpmCy;
	public float innerRadius;
	public float rimWidth;
	public float speedValueSize;
	public float rpmValueSize;
	public float dialUnitSize;
	public float dialNumberSize;
	public float barX;
	public float barTop;
	public float barBottom;
	public float barWidth;
	public float throttlePercentY;
	public float throttleLabelY;
	public float throttleTextSize;
	public float throttleLabelSize;

	// page D
	public float speedTapeLeft;
	public float speedTapeRight;
	public float rpmTapeLeft;
	public float rpmTapeRight;
	public float tapeTop;
	public float tapeBottom;
	public float speedTapeValueSize;
	public float rpmTapeValueSize;
	public float tapeNumberSize;
	public float tapeHeaderY;
	public float tapeHeaderSize;
	public float speedPixelsPerLabel;
	public float rpmPixelsPerLabel;
	public float gaugeLeftCx;
	public float gaugeRightCx;
	public float gaugeCy;
	public float gaugeRadius;
	public float gaugeLabelY;
	public float gaugeValueY;
	public float gaugeLabelSize;
	public float gaugeValueSize;
	public float barLeft;
	public float barRight;
	public float barValueLeft;
	public float barLabelLeft;
	public float coolantBarY;
	public float batteryBarY;
	public float barValueSize;
	public float barLabelSize;

	// both pages
	public float separatorY;
	public int cellCount;
	public final float[] cellCx = new float[MAX_CELLS];
	public final String[] cellLabel = new String[MAX_CELLS];
	public final String[] cellValue = new String[MAX_CELLS];
	public final float[] cellLabelY = new float[MAX_CELLS];
	public final float[] cellValueY = new float[MAX_CELLS];
	public final float[] cellWidth = new float[MAX_CELLS];
	public float cellValueSize;
	public float cellLabelSize;

	// the menu button
	public float menuCx;
	public float menuCy;
	public float menuRadius;

	// the mark button, which is at least 48dp in both directions
	public float markCx;
	public float markCy;
	public float markW;
	/** the mark button is round, the same size as the menu button */
	public float markRadius;
	public float markH;

	// the recording mark
	public int recordingStyle;
	public float recordingX;
	public float recordingY;
	public float recordingDotRadius;
	public float recordingTextSize;
	/** the baseline of the word under the dot, when the mark is drawn above */
	public float recordingWordBaseline;
	/** half the width of the recording word */
	public float recordingHalfW;
	/** the "Connecting to the car" / "Reconnecting data" line */
	public float messageSize;
	public float messageLeftX;
	public float messageBaseline;
	public float messageMiddleX;
	public float messageHalfW;
	/** true when the message is centred in the free band between the tapes */
	public boolean messageBetweenTapes;
	/** the DEMO label, right aligned in the corner */
	public float demoSize;
	public float demoRightX;
	public float demoBaseline;
	public float demoHalfW;

	private TextMeasure measure;
	private float density = 1f;

	private CockpitGeometry(int page, float w, float h)
	{
		this.page = page;
		this.w = w;
		this.h = h;
		this.landscape = w >= h;
	}

	/**
	 * @param w screen width in pixels
	 * @param h screen height in pixels
	 * @param labels the words the page writes
	 * @return the layout of page C
	 */
	public static CockpitGeometry car(float w, float h, CockpitLabels labels,
	                                  TextMeasure measure, float density)
	{
		CockpitGeometry g = new CockpitGeometry(PAGE_CAR, w, h);
		g.measure = measure;
		g.density = density;
		g.buildCar(labels);
		return g;
	}

	/**
	 * @param w screen width in pixels
	 * @param h screen height in pixels
	 * @param labels the words the page writes
	 * @return the layout of page D
	 */
	public static CockpitGeometry aircraft(float w, float h, CockpitLabels labels,
	                                       TextMeasure measure, float density)
	{
		CockpitGeometry g = new CockpitGeometry(PAGE_AIRCRAFT, w, h);
		g.measure = measure;
		g.density = density;
		g.buildAircraft(labels);
		return g;
	}

	/**
	 * @param text the longest value the box has to hold
	 * @param wanted the size the height asks for
	 * @param allowed how wide the box is
	 * @return the size, shrunk when the value would not fit
	 */
	private float fit(String text, float wanted, float allowed)
	{
		if (measure == null)
		{
			return wanted;
		}
		float width = measure.width(text, wanted, true);
		if (width <= allowed || width <= 0f)
		{
			return wanted;
		}
		return wanted * allowed / width;
	}

	private void buildCar(CockpitLabels labels)
	{
		cellValueSize = h * (landscape ? 0.053f : 0.024f);
		cellLabelSize = h * (landscape ? 0.030f : 0.013f);
		if (landscape)
		{
			dialRadius = Math.min(h * 0.36f, w * 0.215f);
			speedCx = w * 0.25f;
			rpmCx = w * 0.75f;
			speedCy = h * 0.44f;
			rpmCy = h * 0.44f;
			barX = w * 0.5f;
			barTop = h * 0.30f;
			barBottom = h * 0.575f;
			barWidth = Math.max(w * 0.010f, h * 0.016f);
			throttlePercentY = barTop - h * 0.020f;
			throttleLabelY = barBottom + h * 0.050f;
			throttleTextSize = h * 0.038f;
			throttleLabelSize = h * 0.028f;
			recordingStyle = RECORDING_ABOVE;
			recordingX = w * 0.5f;
			recordingY = h * 0.030f;
			recordingTextSize = h * 0.026f;
			messageSize = cellLabelSize * 1.1f;
			messageLeftX = 12f * density;
			messageBaseline = 10f * density + messageSize;
			demoSize = cellLabelSize * 1.2f;
			demoRightX = w - 12f * density;
			demoBaseline = 20f * density;
			separatorY = 0f;
			// five cells in one row
			cellCount = 5;
			float rowValueY = h * 0.945f;
			for (int i = 0; i < 5; i++)
			{
				cellCx[i] = w * (0.1f + 0.2f * i);
				cellWidth[i] = w * 0.19f;
				cellValueY[i] = rowValueY;
				cellLabelY[i] = rowValueY - cellValueSize * 0.95f - cellLabelSize * 0.35f;
			}
		}
		else
		{
			speedCx = w * 0.42f;
			rpmCx = w * 0.42f;
			barX = w * 0.87f;
			barTop = h * 0.12f;
			barBottom = h * 0.60f;
			barWidth = Math.max(w * 0.020f, h * 0.008f);
			throttlePercentY = barTop - h * 0.010f;
			throttleLabelY = barBottom + h * 0.030f;
			throttleTextSize = h * 0.020f;
			throttleLabelSize = h * 0.015f;
			recordingStyle = RECORDING_ABOVE;
			recordingX = w * 0.5f;
			recordingY = h * 0.022f;
			recordingTextSize = h * 0.014f;
			messageSize = cellLabelSize * 1.1f;
			messageLeftX = 12f * density;
			messageBaseline = 10f * density + messageSize;
			demoSize = cellLabelSize * 1.2f;
			demoRightX = w - 12f * density;
			demoBaseline = 20f * density;
			separatorY = 0f;
			// three cells in one row and two in the next
			cellCount = 5;
			float firstValueY = h * 0.815f;
			float secondValueY = h * 0.925f;
			for (int i = 0; i < 3; i++)
			{
				cellCx[i] = w * (0.1667f + 0.3333f * i);
				cellWidth[i] = w * 0.34f;
				cellValueY[i] = firstValueY;
				cellLabelY[i] = firstValueY - cellValueSize * 0.95f - cellLabelSize * 0.35f;
			}
			for (int i = 3; i < 5; i++)
			{
				cellCx[i] = w * (0.25f + 0.5f * (i - 3));
				cellWidth[i] = w * 0.50f;
				cellValueY[i] = secondValueY;
				cellLabelY[i] = secondValueY - cellValueSize * 0.95f - cellLabelSize * 0.35f;
			}
			// The lower dial has to end clear of the first row: the "Trip" label
			// sits right under it, and a gap which only just exists reads as
			// touching. So the dials are sized to leave the gap.
			float rowTop = cellLabelY[0] - cellLabelSize;
			float dialGap = h * 0.030f;
			float room = rowTop - dialGap - h * 0.054f - h * 0.02f;
			dialRadius = Math.min(Math.min(w * 0.36f, h * 0.175f),
				Math.max(room / 4f, h * 0.05f));
			// the dials start under the recording mark and fill the space
			speedCy = h * 0.054f + dialRadius;
			rpmCy = speedCy + dialRadius * 2f + h * 0.02f;
		}
		// the menu button: under the throttle bar in landscape, top right in
		// portrait, never less than 48dp across
		if (landscape)
		{
			menuRadius = Math.max(h * 0.045f, 24f * density);
			// the free band between the throttle label and the bottom row
			float bandTop = throttleLabelY + throttleLabelSize * 0.4f;
			float bandBottom = cellLabelY[0] - cellLabelSize * 0.8f;
			menuCx = w * 0.5f;
			menuCy = (bandTop + bandBottom) / 2f;
		}
		else
		{
			// 56dp across in portrait, so it does not weigh as much as the dials
			menuRadius = 28f * density;
			// under the throttle label, right of the dials and above the rows
			menuCx = w * 0.88f;
			menuCy = h * 0.71f;
		}
		recordingDotRadius = recordingTextSize * 0.45f;
		recordingWordBaseline = recordingY + recordingDotRadius + recordingTextSize;
		measureMessageAndDemo(labels);
		// the flag goes above the menu, in the same column: the throttle bar gives
		// way, the dials keep their size
		makeRoomAboveMenu();
		placeMarkButton(false, true);
		innerRadius = dialRadius * 0.45f;
		rimWidth = dialRadius * 0.03f;
		speedValueSize = dialRadius * 0.46f;
		rpmValueSize = dialRadius * 0.31f;
		dialUnitSize = dialRadius * 0.09f;
		dialNumberSize = dialRadius * 0.115f;
		cellLabel[0] = labels.battery;
		cellValue[0] = WIDEST_VOLT;
		cellLabel[1] = labels.trip;
		cellValue[1] = WIDEST_DISTANCE;
		cellLabel[2] = labels.fuelUsed;
		cellValue[2] = WIDEST_FUEL;
		cellLabel[3] = labels.per100km;
		cellValue[3] = WIDEST_CONSUMPTION;
		cellLabel[4] = labels.coolant;
		cellValue[4] = WIDEST_COOLANT;
	}

	/**
	 * The mark button sits in the same free band as the menu button, on the other
	 * side of it, so it never lands on a label: the band is the space the page
	 * leaves free. It is at least 48dp in both directions, and it is as wide as
	 * its word needs.
	 */
	private void placeMarkButton(boolean aboveTheMenu)
	{
		placeMarkButton(landscape ? aboveTheMenu : !aboveTheMenu, aboveTheMenu);
	}

	private void placeMarkButton(boolean aboveInLandscape, boolean aboveInPortrait)
	{
		// a round button the size of the menu one, at least 8dp from it and clear of
		// every dial, bar, tape, gauge and label: the first place which fits wins
		markRadius = menuRadius;
		markW = markRadius * 2f;
		markH = markRadius * 2f;
		float gap = 8f * density;
		// half a pixel of slack, so "at least 8dp" is not decided by float rounding
		float step = menuRadius + gap + markRadius + 0.5f;
		float edge = 4f * density + markRadius;
		float[][] places = {
			{menuCx, menuCy - step},
			{menuCx - step, menuCy},
			{menuCx + step, menuCy},
			{menuCx, menuCy + step},
			{w * 0.5f, edge},
			{w * 0.5f, h - edge},
			{edge, edge},
			{w - edge, edge},
			{edge, h - edge},
			{w - edge, h - edge},
		};
		for (float[] place : places)
		{
			if (markClearAt(place[0], place[1], gap))
			{
				markCx = place[0];
				markCy = place[1];
				return;
			}
		}
		markCx = places[0][0];
		markCy = places[0][1];
	}

	/**
	 * @param cx where the mark button would sit
	 * @param cy and where
	 * @param gap how far it has to stay from the menu button
	 * @return true when nothing else is there
	 */
	/** @return that size, shrunk until the widest word fits the room */
	private float fitLabels(float size, float allowed, String... words)
	{
		if (measure == null)
		{
			return size;
		}
		float widest = 0f;
		for (String word : words)
		{
			widest = Math.max(widest, measure.width(word, size, false));
		}
		if (widest <= allowed || widest <= 0f)
		{
			return size;
		}
		return size * allowed / widest;
	}

	/** measures the words the page writes over the dials, so a button can avoid them */
	private void measureMessageAndDemo(CockpitLabels labels)
	{
		if (measure == null)
		{
			messageHalfW = 0f;
			demoHalfW = 0f;
			recordingHalfW = 0f;
			return;
		}
		// the wider of the two messages, so the place holds whichever one shows
		messageHalfW = Math.max(measure.width(labels.connecting, messageSize, true),
			measure.width(labels.reconnecting, messageSize, true)) / 2f;
		demoHalfW = measure.width(labels.demo, demoSize, true) / 2f;
		recordingHalfW = measure.width(labels.recording, recordingTextSize, true) / 2f;
		if (messageBetweenTapes)
		{
			messageMiddleX = (speedTapeRight + rpmTapeLeft) / 2f;
			messageLeftX = messageMiddleX;
		}
		else
		{
			messageMiddleX = messageLeftX + messageHalfW;
		}
	}

	/**
	 * The flag sits above the menu button, in its column. The throttle bar and its
	 * label give way: the bar stops above the label, the label above the flag. The
	 * dials are not touched.
	 */
	private void makeRoomAboveMenu()
	{
		float gap = 8f * density;
		float step = menuRadius + gap + menuRadius + 0.5f;
		float flagCy = menuCy - step;
		float labelBaseline = flagCy - menuRadius - gap - throttleLabelSize * 0.3f;
		float shortened = labelBaseline - throttleLabelSize - gap;
		if (shortened > barTop + h * 0.05f)
		{
			throttleLabelY = labelBaseline;
			barBottom = shortened;
		}
	}

	private boolean markClearAt(float cx, float cy, float gap)
	{
		// a margin of its own size around the button, so it never looks wedged against
		// a tape, a dial or a bar
		float r = markRadius + 8f * density;
		if (cx - markRadius < 0f || cx + markRadius > w
			|| cy - markRadius < 0f || cy + markRadius > h)
		{
			return false;
		}
		if (circleTouchesCircle(cx, cy, markRadius + gap, menuCx, menuCy, menuRadius))
		{
			return false;
		}
		for (int i = 0; i < cellCount; i++)
		{
			if (touches(cx, cy, r, cellCx[i], cellLabelY[i], cellLabelSize,
				cellWidth[i] / 2f) || touches(cx, cy, r, cellCx[i], cellValueY[i],
				cellValueSize, cellWidth[i] / 2f))
			{
				return false;
			}
		}
		if (touchesRecording(cx, cy, r) || touchesDemo(cx, cy, r)
			|| touchesMessage(cx, cy, r))
		{
			return false;
		}
		if (page == PAGE_CAR)
		{
			if (circleTouchesCircle(cx, cy, r, speedCx, speedCy, dialRadius)
				|| circleTouchesCircle(cx, cy, r, rpmCx, rpmCy, dialRadius)
				|| touchesBar(cx, cy, r))
			{
				return false;
			}
			if (touches(cx, cy, r, barX, throttlePercentY, throttleTextSize,
				throttleTextSize) || touches(cx, cy, r, barX, throttleLabelY,
				throttleLabelSize, throttleLabelSize))
			{
				return false;
			}
		}
		else
		{
			if (circleTouchesCircle(cx, cy, r, gaugeLeftCx, gaugeCy, gaugeRadius)
				|| circleTouchesCircle(cx, cy, r, gaugeRightCx, gaugeCy, gaugeRadius)
				|| touchesTape(cx, cy, r))
			{
				return false;
			}
			if (touches(cx, cy, r, recordingX, recordingY, recordingTextSize,
				recordingTextSize))
			{
				return false;
			}
		}
		return true;
	}

	/** @return true when that circle touches the throttle bar */
	private boolean touchesBar(float cx, float cy, float radius)
	{
		float halfW = barWidth / 2f;
		float nearestX = Math.max(barX - halfW, Math.min(cx, barX + halfW));
		float nearestY = Math.max(barTop, Math.min(cy, barBottom));
		float dx = cx - nearestX;
		float dy = cy - nearestY;
		return dx * dx + dy * dy < radius * radius;
	}

	/** @return true when that circle touches the speed tape */
	private boolean touchesTape(float cx, float cy, float radius)
	{
		float nearestX = Math.max(speedTapeLeft, Math.min(cx, speedTapeRight));
		float nearestY = Math.max(tapeTop, Math.min(cy, tapeBottom));
		float dx = cx - nearestX;
		float dy = cy - nearestY;
		return dx * dx + dy * dy < radius * radius;
	}

	private void buildAircraft(CockpitLabels labels)
	{
		cellValueSize = h * (landscape ? 0.053f : 0.024f);
		cellLabelSize = h * (landscape ? 0.030f : 0.012f);
		if (landscape)
		{
			speedTapeLeft = w * 0.03f;
			speedTapeRight = w * 0.28f;
			rpmTapeLeft = w * 0.72f;
			rpmTapeRight = w * 0.97f;
			tapeTop = h * 0.13f;
			tapeBottom = h * 0.80f;
			speedTapeValueSize = fit(WIDEST_SPEED, h * 0.17f,
				(speedTapeRight - speedTapeLeft) * 0.86f);
			rpmTapeValueSize = fit(WIDEST_RPM, h * 0.13f, (rpmTapeRight - rpmTapeLeft) * 0.86f);
			tapeNumberSize = (speedTapeRight - speedTapeLeft) * 0.13f;
			tapeHeaderY = h * 0.075f;
			tapeHeaderSize = (speedTapeRight - speedTapeLeft) * 0.11f;
			speedPixelsPerLabel = h * 0.072f;
			rpmPixelsPerLabel = h * 0.072f;
			gaugeRadius = Math.min(w * 0.075f, h * 0.13f);
			gaugeLeftCx = w * 0.40f;
			gaugeRightCx = w * 0.60f;
			gaugeCy = h * 0.34f;
			gaugeLabelSize = h * 0.028f;
			gaugeValueSize = h * 0.038f;
			gaugeLabelY = gaugeCy - gaugeRadius - gaugeLabelSize * 0.6f;
			gaugeValueY = gaugeCy + gaugeRadius * 0.62f;
			barLeft = w * 0.46f;
			barRight = w * 0.60f;
			barValueLeft = w * 0.355f;
			barLabelLeft = w * 0.615f;
			coolantBarY = h * 0.505f;
			batteryBarY = h * 0.575f;
			barValueSize = h * 0.032f;
			barLabelSize = h * 0.028f;
			separatorY = h * 0.815f;
			recordingStyle = RECORDING_AT_END;
			recordingX = w - h * 0.02f;
			recordingY = h * 0.945f;
			recordingTextSize = h * 0.026f;
			// three cells, and the recording mark at the right end
			cellCount = 3;
			float rowValueY = h * 0.945f;
			float[] centres = {0.25f, 0.45f, 0.65f};
			for (int i = 0; i < 3; i++)
			{
				cellCx[i] = w * centres[i];
				cellWidth[i] = w * 0.18f;
				cellValueY[i] = rowValueY;
				cellLabelY[i] = rowValueY - cellValueSize * 0.95f - cellLabelSize * 0.35f;
			}
		}
		else
		{
			speedTapeLeft = w * 0.04f;
			speedTapeRight = w * 0.44f;
			rpmTapeLeft = w * 0.56f;
			rpmTapeRight = w * 0.96f;
			tapeTop = h * 0.06f;
			tapeBottom = h * 0.33f;
			float tapeWidth = speedTapeRight - speedTapeLeft;
			speedTapeValueSize = fit(WIDEST_SPEED, h * 0.075f, tapeWidth * 0.86f);
			rpmTapeValueSize = fit(WIDEST_RPM, h * 0.075f, tapeWidth * 0.86f);
			tapeNumberSize = Math.min(tapeWidth * 0.13f, h * 0.030f);
			tapeHeaderY = h * 0.035f;
			tapeHeaderSize = Math.min(tapeWidth * 0.11f, h * 0.026f);
			speedPixelsPerLabel = (tapeBottom - tapeTop) * 0.18f;
			rpmPixelsPerLabel = speedPixelsPerLabel;
			gaugeRadius = Math.min(w * 0.16f, h * 0.062f);
			gaugeLeftCx = w * 0.30f;
			gaugeRightCx = w * 0.70f;
			gaugeCy = h * 0.46f;
			gaugeLabelSize = h * 0.014f;
			gaugeValueSize = h * 0.019f;
			gaugeLabelY = gaugeCy - gaugeRadius - gaugeLabelSize * 0.6f;
			gaugeValueY = gaugeCy + gaugeRadius * 0.62f;
			barLeft = w * 0.44f;
			barRight = w * 0.62f;
			barValueLeft = w * 0.28f;
			barLabelLeft = w * 0.645f;
			coolantBarY = h * 0.585f;
			batteryBarY = h * 0.650f;
			barValueSize = h * 0.017f;
			barLabelSize = h * 0.014f;
			separatorY = h * 0.750f;
			recordingStyle = RECORDING_AT_END;
			recordingX = w - w * 0.04f;
			recordingY = h * 0.930f;
			recordingTextSize = h * 0.014f;
			// one row of three cells over the full width
			cellCount = 3;
			float rowValueY = h * 0.845f;
			float[] centres = {0.18f, 0.50f, 0.82f};
			for (int i = 0; i < 3; i++)
			{
				cellCx[i] = w * centres[i];
				cellWidth[i] = w * 0.32f;
				cellValueY[i] = rowValueY;
				cellLabelY[i] = rowValueY - cellValueSize * 0.95f - cellLabelSize * 0.35f;
			}
		}
		// the two words under the gauges have to fit the gauge at every size
		gaugeLabelSize = fitLabels(gaugeLabelSize, gaugeRadius * 2f, labels.throttleOpen,
			labels.engineLoad);
		gaugeLabelY = gaugeCy - gaugeRadius - gaugeLabelSize * 0.6f;
		cellLabel[0] = labels.trip;
		cellValue[0] = WIDEST_DISTANCE;
		cellLabel[1] = labels.fuelUsed;
		cellValue[1] = WIDEST_FUEL;
		cellLabel[2] = labels.per100km;
		cellValue[2] = WIDEST_CONSUMPTION;
		recordingDotRadius = recordingTextSize * 0.45f;
		recordingWordBaseline = recordingY;
		messageSize = cellLabelSize * 1.1f;
		if (landscape)
		{
			// between the tapes, under the battery bar and above the divider
			messageBetweenTapes = true;
			messageMiddleX = (speedTapeRight + rpmTapeLeft) / 2f;
			messageBaseline = batteryBarY + (separatorY - batteryBarY) * 0.55f
				+ messageSize * 0.35f;
			messageLeftX = messageMiddleX;
		}
		else
		{
			messageLeftX = 12f * density;
			messageBaseline = separatorY - messageSize * 0.6f;
			messageMiddleX = messageLeftX;
		}
		demoSize = cellLabelSize * 1.2f;
		demoRightX = w - 12f * density;
		demoBaseline = 20f * density;
		measureMessageAndDemo(labels);
		// the menu button at the bottom left, clear of the cells and the mark
		menuRadius = landscape ? Math.max(h * 0.045f, 24f * density) : 28f * density;
		if (landscape)
		{
			menuCx = w * 0.06f + menuRadius * 0.5f;
			menuCy = h * 0.945f - menuRadius * 0.2f;
		}
		else
		{
			menuCx = w * 0.10f;
			menuCy = h * 0.945f;
		}
		placeMarkButton(true, false);
	}

	/** @return the x of the centre of a tape */
	public float speedTapeCx()
	{
		return (speedTapeLeft + speedTapeRight) / 2f;
	}

	/** @return the x of the centre of the rev tape */
	public float rpmTapeCx()
	{
		return (rpmTapeLeft + rpmTapeRight) / 2f;
	}

	/**
	 * Everything that would overlap, run off the page, or not fit its space.
	 *
	 * @param labels the words the page writes
	 * @param measure how wide a piece of text really is
	 * @return one line per problem, empty when the page fits
	 */
	public List<String> problems(CockpitLabels labels, TextMeasure measure)
	{
		List<String> out = new ArrayList<String>();
		// the bottom row cells
		for (int i = 0; i < cellCount; i++)
		{
			float labelW = measure.width(cellLabel[i], cellLabelSize, false);
			float valueW = measure.width(cellValue[i], cellValueSize, true);
			if (labelW > cellWidth[i])
			{
				out.add("cell " + i + " label is " + (int) labelW + " wide in " + (int) cellWidth[i]);
			}
			if (valueW > cellWidth[i])
			{
				out.add("cell " + i + " value is " + (int) valueW + " wide in " + (int) cellWidth[i]);
			}
			float left = cellCx[i] - valueW / 2f;
			float right = cellCx[i] + valueW / 2f;
			if (left < 0f || right > w)
			{
				out.add("cell " + i + " runs off the page");
			}
			if (cellLabelY[i] - cellLabelSize * 0.8f < 0f)
			{
				out.add("cell " + i + " label is cut at the top");
			}
			if (cellValueY[i] + cellValueSize * 0.25f > h)
			{
				out.add("cell " + i + " value is cut at the bottom");
			}
			// the label must stay clear of the value under it
			if (cellLabelY[i] > cellValueY[i] - cellValueSize * 0.85f)
			{
				out.add("cell " + i + " label touches its value");
			}
			// two cells of the same row must not touch
			for (int j = i + 1; j < cellCount; j++)
			{
				if (Math.abs(cellValueY[j] - cellValueY[i]) < 1f)
				{
					float gap = Math.abs(cellCx[j] - cellCx[i])
						- (measure.width(cellValue[i], cellValueSize, true)
						+ measure.width(cellValue[j], cellValueSize, true)) / 2f;
					if (gap < cellValueSize * 0.2f)
					{
						out.add("cells " + i + " and " + j + " touch");
					}
				}
			}
		}
		menuProblems(labels, measure, out);
		markProblems(labels, measure, out);
		if (page == PAGE_CAR)
		{
			carProblems(labels, measure, out);
		}
		else
		{
			aircraftProblems(labels, measure, out);
		}
		return out;
	}

	/** the mark button must be large enough, on the page, and clear of every label */
	private void markProblems(CockpitLabels labels, TextMeasure measure, List<String> out)
	{
		// a placement which predates the round button still gets checked, with the
		// radius its own box implies
		float markRadius = this.markRadius > 0f ? this.markRadius
			: Math.min(markW, markH) / 2f;
		if (markRadius * 2f < 48f * density)
		{
			out.add("the mark button is smaller than 48dp");
		}
		if (markCx - markRadius < 0f || markCx + markRadius > w
			|| markCy - markRadius < 0f || markCy + markRadius > h)
		{
			out.add("the mark button runs off the page");
		}
		// it is a round button next to the menu one, with room between them
		if (circleTouchesCircle(markCx, markCy, markRadius + 8f * density, menuCx, menuCy,
			menuRadius))
		{
			out.add("the mark button is closer than 8dp to the menu button");
		}
		if (touchesRecording(markCx, markCy, markRadius))
		{
			out.add("the mark button covers the recording mark");
		}
		if (touchesDemo(markCx, markCy, markRadius))
		{
			out.add("the mark button covers the DEMO label");
		}
		if (touchesMessage(markCx, markCy, markRadius))
		{
			out.add("the mark button covers the connecting message");
		}
		for (int i = 0; i < cellCount; i++)
		{
			if (touches(markCx, markCy, markRadius, cellCx[i], cellLabelY[i], cellLabelSize,
				cellWidth[i] / 2f))
			{
				out.add("the mark button touches cell " + i + " label");
			}
			if (touches(markCx, markCy, markRadius, cellCx[i], cellValueY[i], cellValueSize,
				cellWidth[i] / 2f))
			{
				out.add("the mark button touches cell " + i + " value");
			}
		}
		if (page == PAGE_CAR)
		{
			if (circleTouchesCircle(markCx, markCy, markRadius, speedCx, speedCy, dialRadius))
			{
				out.add("the mark button touches the speed dial");
			}
			if (circleTouchesCircle(markCx, markCy, markRadius, rpmCx, rpmCy, dialRadius))
			{
				out.add("the mark button touches the rpm dial");
			}
			if (touchesBar(markCx, markCy, markRadius))
			{
				out.add("the mark button touches the throttle bar");
			}
			if (touches(markCx, markCy, markRadius, barX, throttlePercentY, throttleTextSize,
				measure.width(WIDEST_PERCENT, throttleTextSize, true) / 2f))
			{
				out.add("the mark button touches the throttle percent");
			}
			if (touches(markCx, markCy, markRadius, barX, throttleLabelY, throttleLabelSize,
				measure.width(labels.throttle, throttleLabelSize, false) / 2f))
			{
				out.add("the mark button touches the throttle label");
			}
		}
		else
		{
			if (circleTouchesCircle(markCx, markCy, markRadius, gaugeLeftCx, gaugeCy,
				gaugeRadius) || circleTouchesCircle(markCx, markCy, markRadius, gaugeRightCx,
				gaugeCy, gaugeRadius))
			{
				out.add("the mark button touches a gauge");
			}
			if (touchesTape(markCx, markCy, markRadius))
			{
				out.add("the mark button touches the speed tape");
			}
			if (touches(markCx, markCy, markRadius, recordingX, recordingY, recordingTextSize,
				measure.width(labels.recording, recordingTextSize, true) / 2f))
			{
				out.add("the mark button touches the recording mark");
			}
		}
	}

	/** @return true when that circle covers the recording dot or its word */
	private boolean touchesRecording(float cx, float cy, float radius)
	{
		if (recordingStyle == RECORDING_ABOVE)
		{
			if (touches(cx, cy, radius, recordingX, recordingY, recordingTextSize,
				recordingTextSize))
			{
				return true;
			}
			return touches(cx, cy, radius, recordingX,
				recordingWordBaseline - recordingTextSize * 0.5f, recordingTextSize,
				recordingHalfW);
		}
		return touches(cx, cy, radius, recordingX - recordingDotRadius * 2f, recordingY,
			recordingTextSize, recordingHalfW + recordingDotRadius * 2f);
	}

	/** @return true when that circle covers the DEMO label */
	private boolean touchesDemo(float cx, float cy, float radius)
	{
		if (demoHalfW <= 0f)
		{
			return false;
		}
		return touches(cx, cy, radius, demoRightX - demoHalfW, demoBaseline, demoSize,
			demoHalfW);
	}

	/** @return true when that circle covers the connecting or reconnecting message */
	private boolean touchesMessage(float cx, float cy, float radius)
	{
		if (messageHalfW <= 0f)
		{
			return false;
		}
		return touches(cx, cy, radius, messageMiddleX, messageBaseline, messageSize,
			messageHalfW);
	}

	/** @return true when the rectangle of the mark button covers that text */
	private boolean touchesRect(float cx, float baseline, float size, float halfTextW)
	{
		float top = baseline - size;
		float bottom = baseline + size * 0.25f;
		float left = cx - halfTextW;
		float right = cx + halfTextW;
		return markCx - markW / 2f < right && markCx + markW / 2f > left
			&& markCy - markH / 2f < bottom && markCy + markH / 2f > top;
	}

	/** the menu button must stay on the page and clear of every piece of text */
	private void menuProblems(CockpitLabels labels, TextMeasure measure, List<String> out)
	{
		if (menuRadius * 2f < 48f * density)
		{
			out.add("the menu button is smaller than 48dp");
		}
		if (!landscape && menuRadius * 2f > 60f * density)
		{
			out.add("the menu button is larger than 60dp in portrait");
		}
		if (menuCx - menuRadius < 0f || menuCx + menuRadius > w
			|| menuCy - menuRadius < 0f || menuCy + menuRadius > h)
		{
			out.add("the menu button runs off the page");
		}
		float gap = menuRadius * 0.15f;
		for (int i = 0; i < cellCount; i++)
		{
			float labelW = measure.width(cellLabel[i], cellLabelSize, false);
			float valueW = measure.width(cellValue[i], cellValueSize, true);
			float half = Math.max(labelW, valueW) / 2f + gap;
			if (touches(menuCx, menuCy, menuRadius, cellCx[i], cellLabelY[i],
				cellLabelSize, half))
			{
				out.add("the menu button touches cell " + i + " label");
			}
			if (touches(menuCx, menuCy, menuRadius, cellCx[i], cellValueY[i],
				cellValueSize, half))
			{
				out.add("the menu button touches cell " + i + " value");
			}
		}
		if (page == PAGE_CAR)
		{
			float percentW = measure.width(WIDEST_PERCENT, throttleTextSize, true) / 2f + gap;
			if (touches(menuCx, menuCy, menuRadius, barX, throttlePercentY, throttleTextSize,
				percentW))
			{
				out.add("the menu button touches the throttle percent");
			}
			float labelW = measure.width(labels.throttle, throttleLabelSize, false) / 2f + gap;
			if (touches(menuCx, menuCy, menuRadius, barX, throttleLabelY, throttleLabelSize,
				labelW))
			{
				out.add("the menu button touches the throttle label");
			}
			if (circleTouchesCircle(menuCx, menuCy, menuRadius, speedCx, speedCy, dialRadius)
				|| circleTouchesCircle(menuCx, menuCy, menuRadius, rpmCx, rpmCy, dialRadius))
			{
				out.add("the menu button touches a dial");
			}
		}
		else
		{
			if (circleTouchesCircle(menuCx, menuCy, menuRadius, gaugeLeftCx, gaugeCy,
				gaugeRadius) || circleTouchesCircle(menuCx, menuCy, menuRadius, gaugeRightCx,
				gaugeCy, gaugeRadius))
			{
				out.add("the menu button touches a gauge");
			}
			if (touches(menuCx, menuCy, menuRadius, recordingX, recordingY, recordingTextSize,
				measure.width(labels.recording, recordingTextSize, true) / 2f + gap))
			{
				out.add("the menu button touches the recording mark");
			}
		}
	}

	/** a circle against a centred line of text */
	private boolean touches(float cx, float cy, float radius, float textCx, float baseline,
	                        float textSize, float halfWidth)
	{
		float nearestX = Math.max(textCx - halfWidth, Math.min(cx, textCx + halfWidth));
		float top = baseline - textSize * 0.8f;
		float bottom = baseline + textSize * 0.25f;
		float nearestY = Math.max(top, Math.min(cy, bottom));
		float dx = cx - nearestX;
		float dy = cy - nearestY;
		return dx * dx + dy * dy < radius * radius;
	}

	/** two circles against each other */
	private boolean circleTouchesCircle(float ax, float ay, float ar, float bx, float by, float br)
	{
		float dx = ax - bx;
		float dy = ay - by;
		float sum = ar + br;
		return dx * dx + dy * dy < sum * sum;
	}

	private void carProblems(CockpitLabels labels, TextMeasure measure, List<String> out)
	{
		float dialBottom = Math.max(speedCy, rpmCy) + dialRadius;
		float rowTop = cellLabelY[0] - cellLabelSize;
		if (dialBottom > rowTop)
		{
			out.add("a dial touches the bottom row");
		}
		if (!landscape && dialBottom > rowTop - h * 0.020f)
		{
			out.add("a dial is too close to the bottom row");
		}
		float speedRight = speedCx + dialRadius;
		float rpmLeft = rpmCx - dialRadius;
		if (landscape)
		{
			if (speedRight > barX - barWidth)
			{
				out.add("the speed dial touches the throttle bar");
			}
			if (rpmLeft < barX + barWidth)
			{
				out.add("the rev dial touches the throttle bar");
			}
		}
		else if (speedCx + dialRadius > barX - barWidth
			|| rpmCx + dialRadius > barX - barWidth)
		{
			out.add("a dial touches the throttle bar");
		}
		if (speedCy - dialRadius < recordingY + recordingTextSize * 1.2f
			&& recordingStyle == RECORDING_ABOVE)
		{
			out.add("the recording mark touches the speed dial");
		}
		if (throttlePercentY - throttleTextSize < 0f)
		{
			out.add("the throttle percent is cut at the top");
		}
		float percentW = measure.width(WIDEST_PERCENT, throttleTextSize, true);
		if (percentW > w * 0.2f)
		{
			out.add("the throttle percent is too wide for the space between the dials");
		}
		float labelW = measure.width(labels.throttle, throttleLabelSize, false);
		if (labelW > w * 0.2f)
		{
			out.add("the throttle label is too wide for the space between the dials");
		}
		if (throttleLabelY > rowTop)
		{
			out.add("the throttle label touches the bottom row");
		}
		// the big numbers have to fit inside the inner circle
		float speedW = measure.width(WIDEST_SPEED, speedValueSize, true);
		if (speedW > innerRadius * 1.95f)
		{
			out.add("the speed number does not fit the inner circle");
		}
		float rpmW = measure.width(WIDEST_RPM, rpmValueSize, true);
		if (rpmW > innerRadius * 1.95f)
		{
			out.add("the rev number does not fit the inner circle");
		}
		float unitW = Math.max(measure.width(labels.kmh, dialUnitSize, false),
			measure.width(labels.rpm, dialUnitSize, false));
		if (unitW > innerRadius * 1.6f)
		{
			out.add("the dial unit does not fit the inner circle");
		}
	}

	private void aircraftProblems(CockpitLabels labels, TextMeasure measure, List<String> out)
	{
		float tapeW = speedTapeRight - speedTapeLeft;
		if (measure.width("4000", tapeNumberSize, false) > tapeW * 0.55f)
		{
			out.add("a tape number is too wide for the tape");
		}
		if (measure.width(WIDEST_RPM, rpmTapeValueSize, true) > (rpmTapeRight - rpmTapeLeft) * 0.92f)
		{
			out.add("the rev value is wider than its box");
		}
		if (measure.width(WIDEST_SPEED, speedTapeValueSize, true) > tapeW * 0.92f)
		{
			out.add("the speed value is wider than its box");
		}
		if (measure.width(labels.kmh, tapeHeaderSize, false) > tapeW)
		{
			out.add("the speed tape header is wider than the tape");
		}
		if (measure.width(labels.rpm, tapeHeaderSize, false) > (rpmTapeRight - rpmTapeLeft))
		{
			out.add("the rev tape header is wider than the tape");
		}
		if (tapeHeaderY - tapeHeaderSize * 0.8f < 0f)
		{
			out.add("a tape header is cut at the top");
		}
		if (tapeHeaderY > tapeTop - tapeHeaderSize * 0.2f)
		{
			out.add("a tape header touches its tape");
		}
		// the two arc gauges must not touch
		float gap = (gaugeRightCx - gaugeRadius) - (gaugeLeftCx + gaugeRadius);
		if (gap < gaugeRadius * 0.25f)
		{
			out.add("the two arc gauges touch");
		}
		boolean gaugeUnderTape = gaugeCy - gaugeRadius < tapeBottom;
		if (gaugeUnderTape && gaugeLeftCx - gaugeRadius < speedTapeRight)
		{
			out.add("the left gauge touches the speed tape");
		}
		if (gaugeUnderTape && gaugeRightCx + gaugeRadius > rpmTapeLeft)
		{
			out.add("the right gauge touches the rev tape");
		}
		if (measure.width(labels.throttleOpen, gaugeLabelSize, false) > gaugeRadius * 2f)
		{
			out.add("a gauge label is wider than its gauge");
		}
		if (measure.width(labels.engineLoad, gaugeLabelSize, false) > gaugeRadius * 2f)
		{
			out.add("a gauge label is wider than its gauge");
		}
		if (gaugeLabelY > gaugeCy - gaugeRadius)
		{
			out.add("a gauge label touches its gauge");
		}
		if (gaugeCy + gaugeRadius * 0.55f > coolantBarY - barValueSize)
		{
			out.add("the gauges touch the bars");
		}
		if (measure.width(WIDEST_COOLANT, barValueSize, true) > barLeft - barValueLeft)
		{
			out.add("a bar value does not fit before the bar");
		}
		if (measure.width(labels.coolant, barLabelSize, false) > w - barLabelLeft - barLabelSize)
		{
			out.add("a bar label does not fit after the bar");
		}
		if (batteryBarY + barValueSize > separatorY)
		{
			out.add("a bar touches the separator");
		}
		if (separatorY > cellLabelY[0] - cellLabelSize)
		{
			out.add("the separator touches the bottom row");
		}
		if (recordingStyle == RECORDING_AT_END)
		{
			float recordingW = measure.width(labels.recording, recordingTextSize, true);
			float cellRight = cellCx[cellCount - 1]
				+ measure.width(cellValue[cellCount - 1], cellValueSize, true) / 2f;
			boolean sameRow = Math.abs(recordingY - cellValueY[cellCount - 1])
				< cellValueSize;
			if (sameRow && recordingX - recordingW - recordingDotRadius * 3f < cellRight)
			{
				out.add("the recording mark touches the bottom row");
			}
			if (recordingX - recordingW - recordingDotRadius * 3f < 0f)
			{
				out.add("the recording mark runs off the page");
			}
		}
	}
}
