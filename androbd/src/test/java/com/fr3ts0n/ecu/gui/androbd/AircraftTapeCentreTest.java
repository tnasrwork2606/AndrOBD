package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The aircraft tape is centred on the value in the box.
 * <p>
 * His report: at 0 km/h the box shows 0, but the tape behind it is centred on
 * about 30; at 850 rpm it is centred on about 1250. The numbers below zero were
 * left out of the list, but their places were not, so every number moved down
 * the tape by the ones which were left out: the box said 0 while the middle of
 * the tape said 30, and the numbers he could read beside it were 40 and 20.
 * <p>
 * The numbers here are the sizes of his phone: the aircraft page is drawn with
 * the tape 0.27 of the height and one label 0.18 of the tape.
 */
public class AircraftTapeCentreTest
{
	/** the tape of the aircraft page on his phone, in pixels */
	private static final float TAPE = 2316f * 0.27f;
	/** one label of that tape, in pixels */
	private static final float PIXELS_PER_LABEL = TAPE * 0.18f;

	private static TapeScale speedTape()
	{
		return new TapeScale(10.0, PIXELS_PER_LABEL);
	}

	private static TapeScale rpmTape()
	{
		return new TapeScale(500.0, PIXELS_PER_LABEL);
	}

	private static int halfCount(TapeScale tape)
	{
		return tape.labelsInHalf(TAPE / 2f);
	}

	/** the number written nearest the middle of the tape */
	private static TapeScale.Label nearestTheMiddle(TapeScale.Label[] labels)
	{
		TapeScale.Label best = labels[0];
		for (int i = 1; i < labels.length; i++)
		{
			if (Math.abs(labels[i].offset) < Math.abs(best.offset))
			{
				best = labels[i];
			}
		}
		return best;
	}

	@Test
	public void everyNumberSitsWhereItsValueBelongs()
	{
		TapeScale[] tapes = {speedTape(), rpmTape()};
		double[] readings = {0.0, 5.0, 30.0, 118.0, 850.0, 3450.0};
		for (TapeScale tape : tapes)
		{
			for (double middle : readings)
			{
				TapeScale.Label[] labels = tape.labelsFor(middle, halfCount(tape));
				assertTrue("the tape writes something", labels.length > 0);
				for (TapeScale.Label label : labels)
				{
					double atThatPlace = middle
						+ label.offset / tape.stepPixels() * tape.getStep();
					assertEquals("the number written at the place of " + atThatPlace,
						atThatPlace, label.value, tape.getStep() * 0.001);
				}
			}
		}
	}

	@Test
	public void atAStandstillTheTapeIsCentredOnZero()
	{
		TapeScale speed = speedTape();
		TapeScale.Label[] labels = speed.labelsFor(0.0, halfCount(speed));
		assertEquals("nothing below zero is written", 0.0, labels[0].value, 1e-9);
		assertEquals("and zero sits at the middle, in the box", 0f, labels[0].offset,
			0.001f);
		assertEquals("which is the value in the box", 0.0,
			nearestTheMiddle(labels).value, 1e-9);
	}

	@Test
	public void atIdleTheTapeIsCentredOnTheRevsInTheBox()
	{
		TapeScale rpm = rpmTape();
		TapeScale.Label nearest = nearestTheMiddle(rpm.labelsFor(850.0, halfCount(rpm)));
		assertTrue("the middle is on 850, not on 500 or 1500: the nearest number is "
				+ nearest.value, Math.abs(nearest.value - 850.0) <= 250.0);
		assertEquals("and 850 itself sits at the middle of the tape", 0f,
			rpm.offsetFor(850.0, 850.0), 0.001f);
	}

	@Test
	public void nothingIsWrittenBelowZero()
	{
		TapeScale[] tapes = {speedTape(), rpmTape()};
		double[] readings = {0.0, 3.0, 10.0, 850.0};
		for (TapeScale tape : tapes)
		{
			for (double middle : readings)
			{
				for (TapeScale.Label label : tape.labelsFor(middle, halfCount(tape)))
				{
					assertTrue("no number below zero, found " + label.value,
						label.value >= 0.0);
				}
			}
		}
	}

	@Test
	public void theNumbersAreWholeStepsApart()
	{
		TapeScale speed = speedTape();
		TapeScale.Label[] labels = speed.labelsFor(37.0, halfCount(speed));
		for (int i = 1; i < labels.length; i++)
		{
			assertEquals("one step between two numbers", 10.0,
				labels[i].value - labels[i - 1].value, 1e-6);
			assertEquals("and one step between their places", PIXELS_PER_LABEL,
				labels[i].offset - labels[i - 1].offset, 0.01f);
		}
	}
}
