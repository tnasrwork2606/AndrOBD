package com.fr3ts0n.ecu.gui.androbd;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * The DEMO label is on the page, whole, at the sizes the app runs on.
 * <p>
 * The bug: the label was written at a fixed 20dp from the top, whatever its own
 * size. At the car size the label is bigger than that, so its top ran off the page
 * and the word came out cut.
 */
public class CockpitDemoLabelTest
{
	private static final float DENSITY = 2.0f;

	/** the ascent of a font, as Android reports it: about 0.93 of the text size */
	private static final float ASCENT_RATIO = 0.93f;

	private static CockpitLabels labels()
	{
		CockpitLabels labels = new CockpitLabels();
		labels.demo = "DEMO";
		return labels;
	}

	private static float ascentOf(float textSize)
	{
		return -ASCENT_RATIO * textSize;
	}

	private static void labelIsOnThePage(String which, CockpitGeometry geometry, float height)
	{
		float size = geometry.cellLabelSize * 1.2f;
		float top = 4f * DENSITY;
		float baseline = CockpitGeometry.demoLabelBaseline(top, ascentOf(size));

		assertTrue(which + ": the label starts at the top margin, not above the page",
				baseline + ascentOf(size) >= 0f);
		assertTrue(which + ": and it is below it", baseline + ascentOf(size) >= top - 0.01f);
		assertTrue(which + ": the label ends on the page", baseline <= height);
	}

	@Test
	public void theLabelFitsThePhoneInPortrait()
	{
		CockpitGeometry geometry = CockpitGeometry.car(1080f, 1920f, labels(),
				(text, size, bold) -> size * 0.6f * text.length(), DENSITY);
		labelIsOnThePage("phone portrait", geometry, 1920f);
	}

	@Test
	public void theLabelFitsThePhoneInLandscape()
	{
		CockpitGeometry geometry = CockpitGeometry.car(1920f, 1080f, labels(),
				(text, size, bold) -> size * 0.6f * text.length(), DENSITY);
		labelIsOnThePage("phone landscape", geometry, 1080f);
	}

	@Test
	public void theLabelFitsTheCarScreen()
	{
		CockpitGeometry geometry = CockpitGeometry.car(1024f, 600f, labels(),
				(text, size, bold) -> size * 0.6f * text.length(), DENSITY);
		labelIsOnThePage("car", geometry, 600f);
	}

	@Test
	public void theLabelFitsTheBigCarScreen()
	{
		CockpitGeometry geometry = CockpitGeometry.car(1280f, 720f, labels(),
				(text, size, bold) -> size * 0.6f * text.length(), DENSITY);
		labelIsOnThePage("car 720", geometry, 720f);
	}
}
