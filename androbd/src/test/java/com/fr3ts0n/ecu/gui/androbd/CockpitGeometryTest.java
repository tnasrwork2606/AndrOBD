package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * The layout of both pages at the sizes the pages have to fit, measured with the
 * longest values a page can show. Text widths here are modelled conservatively,
 * which is enough to catch a page that overlaps itself; the same check is run
 * with the real fonts outside the app.
 */
public class CockpitGeometryTest
{
	/** a little wider than the real fonts, so the check never passes by luck */
	private static final CockpitGeometry.TextMeasure MEASURE =
		new CockpitGeometry.TextMeasure()
		{
			@Override
			public float width(String content, float sizePx, boolean bold)
			{
				int length = content == null ? 0 : content.length();
				return sizePx * (bold ? 0.60f : 0.56f) * length;
			}
		};

	private CockpitLabels labels()
	{
		CockpitLabels labels = new CockpitLabels();
		labels.kmh = "كم/س";
		labels.rpm = "RPM";
		labels.throttle = "الخانق";
		labels.throttleOpen = "فتحة الخانق";
		labels.engineLoad = "حمل الموتور";
		labels.coolant = "حرارة الموتور";
		labels.battery = "البطارية";
		labels.trip = "الرحلة";
		labels.fuelUsed = "البنزين المستهلك";
		labels.per100km = "لتر / 100 كم";
		labels.perHour = "لتر / ساعة";
		labels.volt = "V";
		labels.celsius = "°C";
		labels.km = "km";
		labels.litre = "L";
		labels.recording = "بيسجل";
		labels.demo = "DEMO";
		labels.notConnected = "غير متصل";
		return labels;
	}

	private void checkPage(int page, float w, float h)
	{
		CockpitLabels labels = labels();
		CockpitGeometry geometry = page == CockpitGeometry.PAGE_CAR
			? CockpitGeometry.car(w, h, labels, MEASURE, 1.0f)
			: CockpitGeometry.aircraft(w, h, labels, MEASURE, 1.0f);
		List<String> problems = geometry.problems(labels, MEASURE);
		assertEquals((int) w + "x" + (int) h + " page " + page + ": " + problems,
			0, problems.size());
	}

	@Test
	public void theOldPlacesAreCaught()
	{
		// H1: the top centre of the car page at the car screen size is where the
		// recording mark is drawn
		CockpitLabels labels = labels();
		CockpitGeometry car = CockpitGeometry.car(1024f, 600f, labels, MEASURE, 1f);
		car.markCx = car.w * 0.5f;
		car.markCy = 4f + car.markRadius;
		List<String> recording = car.problems(labels, MEASURE);
		assertTrue("the recording check must fail at the old car place: " + recording,
			recording.contains("the mark button covers the recording mark"));
		// H2: the top left corner of the car page on the phone is where the
		// connecting message is drawn
		CockpitGeometry phone = CockpitGeometry.car(1080f, 2316f, labels, MEASURE, 1f);
		phone.markCx = 4f + phone.markRadius;
		phone.markCy = 4f + phone.markRadius;
		List<String> message = phone.problems(labels, MEASURE);
		assertTrue("the message check must fail at the old phone place: " + message,
			message.contains("the mark button covers the connecting message"));
	}

	@Test
	public void bothPagesFitAt1024x600()
	{
		checkPage(CockpitGeometry.PAGE_CAR, 1024f, 600f);
		checkPage(CockpitGeometry.PAGE_AIRCRAFT, 1024f, 600f);
	}

	@Test
	public void bothPagesFitAt1280x720()
	{
		checkPage(CockpitGeometry.PAGE_CAR, 1280f, 720f);
		checkPage(CockpitGeometry.PAGE_AIRCRAFT, 1280f, 720f);
	}

	@Test
	public void bothPagesFitOnATallPhone()
	{
		checkPage(CockpitGeometry.PAGE_CAR, 1080f, 2340f);
		checkPage(CockpitGeometry.PAGE_AIRCRAFT, 1080f, 2340f);
	}

	@Test
	public void bothPagesFitAtHisPhoneSize()
	{
		// the sizes he named for the pictures
		checkPage(CockpitGeometry.PAGE_CAR, 1080f, 2316f);
		checkPage(CockpitGeometry.PAGE_AIRCRAFT, 1080f, 2316f);
		checkPage(CockpitGeometry.PAGE_CAR, 2316f, 1080f);
		checkPage(CockpitGeometry.PAGE_AIRCRAFT, 2316f, 1080f);
	}

	@Test
	public void bothPagesFitAt1536x900()
	{
		checkPage(CockpitGeometry.PAGE_CAR, 1536f, 900f);
		checkPage(CockpitGeometry.PAGE_AIRCRAFT, 1536f, 900f);
	}

	@Test
	public void theSizesFollowTheDialRadiusAndTheHeight()
	{
		CockpitLabels labels = labels();
		CockpitGeometry car = CockpitGeometry.car(1024f, 600f, labels, MEASURE, 1.0f);
		assertEquals(car.dialRadius * 0.46f, car.speedValueSize, 0.01f);
		assertEquals(car.dialRadius * 0.31f, car.rpmValueSize, 0.01f);
		assertEquals(car.dialRadius * 0.09f, car.dialUnitSize, 0.01f);
		assertEquals(car.dialRadius * 0.115f, car.dialNumberSize, 0.01f);
		assertEquals(car.dialRadius * 0.45f, car.innerRadius, 0.01f);
		assertEquals(car.dialRadius * 0.03f, car.rimWidth, 0.01f);
		// the dial is limited by the height and by the width
		assertTrue(car.dialRadius <= 600f * 0.36f + 0.01f);
		assertTrue(car.speedCx + car.dialRadius < car.barX - car.barWidth);
		CockpitGeometry aircraft = CockpitGeometry.aircraft(1024f, 600f, labels, MEASURE, 1.0f);
		// the tape values follow the height but never outgrow their box
		// the tape values follow the height and are shrunk only if they would not fit
		assertTrue(aircraft.speedTapeValueSize <= 600f * 0.17f + 0.5f);
		assertTrue(aircraft.speedTapeValueSize > 600f * 0.17f * 0.7f);
		assertTrue(aircraft.rpmTapeValueSize <= 600f * 0.13f + 0.5f);
		assertTrue(aircraft.rpmTapeValueSize > 600f * 0.13f * 0.7f);
		assertEquals(600f * 0.053f, aircraft.cellValueSize, 0.5f);
		assertEquals(600f * 0.030f, aircraft.cellLabelSize, 0.5f);
	}

	@Test
	public void theTwoArcGaugesKeepAClearSpaceBetweenThem()
	{
		CockpitLabels labels = labels();
		CockpitGeometry aircraft = CockpitGeometry.aircraft(1024f, 600f, labels, MEASURE, 1.0f);
		float gap = (aircraft.gaugeRightCx - aircraft.gaugeRadius)
			- (aircraft.gaugeLeftCx + aircraft.gaugeRadius);
		assertTrue("gap " + gap, gap > aircraft.gaugeRadius * 0.25f);
	}

	@Test
	public void pageCHasFiveCellsInTwoRowsInPortrait()
	{
		CockpitLabels labels = labels();
		CockpitGeometry car = CockpitGeometry.car(1080f, 2340f, labels, MEASURE, 2.75f);
		assertEquals(5, car.cellCount);
		// three in the first row, two in the second
		assertEquals(car.cellValueY[0], car.cellValueY[1], 0.01f);
		assertEquals(car.cellValueY[1], car.cellValueY[2], 0.01f);
		assertEquals(car.cellValueY[3], car.cellValueY[4], 0.01f);
		assertTrue(car.cellValueY[3] > car.cellValueY[0]);
	}

	@Test
	public void theMenuButtonIsAtLeast48dpAndClearOfEveryLabel()
	{
		// the sizes a cockpit screen really has
		float[][] screens = {{1024f, 600f, 1.0f}, {1024f, 600f, 1.5f}, {1280f, 720f, 1.5f},
			{1536f, 900f, 1.5f}, {1080f, 2340f, 2.75f}, {1080f, 2316f, 2.75f},
			{2316f, 1080f, 2.75f}};
		for (float[] screen : screens)
		{
			float w = screen[0];
			float h = screen[1];
			float density = screen[2];
			CockpitLabels labels = labels();
			CockpitGeometry car = CockpitGeometry.car(w, h, labels, MEASURE, density);
			CockpitGeometry aircraft = CockpitGeometry.aircraft(w, h, labels, MEASURE, density);
			assertTrue("car button at " + w + "x" + h + " density " + density,
				car.menuRadius * 2f >= 48f * density - 0.5f);
			assertTrue("aircraft button at " + w + "x" + h + " density " + density,
				aircraft.menuRadius * 2f >= 48f * density - 0.5f);
			assertEquals((int) w + "x" + (int) h + " C: " + car.problems(labels, MEASURE),
				0, car.problems(labels, MEASURE).size());
			assertEquals((int) w + "x" + (int) h + " D: " + aircraft.problems(labels, MEASURE),
				0, aircraft.problems(labels, MEASURE).size());
		}
	}

	@Test
	public void theMarkButtonIsAtLeast48dpAndOnThePage()
	{
		float[][] screens = {{1024f, 600f, 1.0f}, {1024f, 600f, 1.5f}, {1280f, 720f, 1.5f},
			{1536f, 900f, 1.5f}, {1080f, 2340f, 2.75f}, {1080f, 2316f, 2.75f},
			{2316f, 1080f, 2.75f}};
		for (float[] screen : screens)
		{
			float w = screen[0];
			float h = screen[1];
			float density = screen[2];
			CockpitLabels labels = labels();
			for (int page = 0; page < 2; page++)
			{
				CockpitGeometry geometry = page == CockpitGeometry.PAGE_CAR
					? CockpitGeometry.car(w, h, labels, MEASURE, density)
					: CockpitGeometry.aircraft(w, h, labels, MEASURE, density);
				String where = (int) w + "x" + (int) h + " page " + page;
				assertTrue(where + ": the mark button is at least 48dp wide",
					geometry.markW >= 48f * density - 0.5f);
				assertTrue(where + ": the mark button is at least 48dp tall",
					geometry.markH >= 48f * density - 0.5f);
				assertTrue(where + ": the mark button is on the page",
					geometry.markCx - geometry.markW / 2f >= 0f
						&& geometry.markCx + geometry.markW / 2f <= w
						&& geometry.markCy - geometry.markH / 2f >= 0f
						&& geometry.markCy + geometry.markH / 2f <= h);
				assertEquals(where + ": " + geometry.problems(labels, MEASURE),
					0, geometry.problems(labels, MEASURE).size());
			}
		}
	}

	@Test
	public void pageDHasOneRowOfThreeInPortrait()
	{
		CockpitLabels labels = labels();
		CockpitGeometry aircraft = CockpitGeometry.aircraft(1080f, 2340f, labels, MEASURE, 2.75f);
		assertEquals(3, aircraft.cellCount);
		assertTrue(aircraft.recordingY > aircraft.cellValueY[0]);
	}
}
