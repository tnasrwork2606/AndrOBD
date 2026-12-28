/*
 * Yaris Monitor - a scrolling tape scale
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * A vertical tape: a value is placed by its distance from the middle. Plain
 * Java, so tape positions can be tested without a phone.
 */
public final class TapeScale
{
	private final double step;
	private final double pixelsPerStep;

	/** how many numbers one tape may write */
	public static final int MAX_LABELS = 64;

	/** one number of a tape: what it says and where it sits */
	public static final class Label
	{
		/** the number written beside the tape */
		public final double value;
		/** the distance above the middle of the tape, negative below it */
		public final float offset;

		public Label(double value, float offset)
		{
			this.value = value;
			this.offset = offset;
		}
	}

	public TapeScale(double step, double pixelsPerStep)
	{
		this.step = Math.max(0.0001, step);
		this.pixelsPerStep = Math.max(0.1, pixelsPerStep);
	}

	public double getStep()
	{
		return step;
	}

	/**
	 * @param value a reading
	 * @param middleValue the value at the middle of the tape
	 * @return the distance in pixels above the middle, negative below
	 */
	public float offsetFor(double value, double middleValue)
	{
		if (Double.isNaN(value) || Double.isNaN(middleValue))
		{
			return 0f;
		}
		return (float) ((value - middleValue) / step * pixelsPerStep);
	}

	/**
	 * @param middleValue the value at the middle of the tape
	 * @return the first label value at or above the middle
	 */
	public double firstLabelAtOrAbove(double middleValue)
	{
		return Math.ceil(middleValue / step) * step;
	}

	/**
	 * @param middleValue the value at the middle of the tape
	 * @param halfHeight how many pixels above and below the middle are shown
	 * @return how many labels fit above and below
	 */
	public int labelsInHalf(double halfHeight)
	{
		return (int) Math.ceil(halfHeight / pixelsPerStep);
	}

	/** @return the distance between two labels in pixels */
	public float stepPixels()
	{
		return (float) pixelsPerStep;
	}

	/**
	 * The numbers a tape writes for a reading: what each one says and where it
	 * sits.
	 * <p>
	 * The number and its place come from the same value, so the box in the middle
	 * always has its own value on the tape behind it. Leaving the numbers below
	 * zero out of the list while keeping their places moved every number down the
	 * tape by the ones which were left out: the box said 0 while the middle of the
	 * tape said 30. Nothing below zero is written at all now, and the part of the
	 * tape under zero stays empty.
	 *
	 * @param middleValue the value in the box at the middle of the tape
	 * @param halfCount how many labels fit above and below the middle
	 * @return the numbers to write, lowest first, none of them below zero
	 */
	public Label[] labelsFor(double middleValue, int halfCount)
	{
		double middle = Double.isNaN(middleValue) ? 0.0 : middleValue;
		int half = Math.max(0, halfCount);
		// the places the tape can show, from its lowest number to its highest
		double lowest = Math.ceil((middle - half * step) / step) * step;
		double highest = Math.ceil((middle + half * step) / step) * step;
		int places = (int) Math.round((highest - lowest) / step) + 1;
		// the tape is empty under zero: the first number written is zero or the
		// lowest place, whichever is higher
		double first = Math.max(0.0, lowest);
		int skipped = (int) Math.round((first - lowest) / step);
		int count = Math.max(0, Math.min(places - skipped, MAX_LABELS));
		Label[] labels = new Label[count];
		for (int i = 0; i < count; i++)
		{
			double value = first + i * step;
			labels[i] = new Label(value, offsetFor(value, middle));
		}
		return labels;
	}
}
