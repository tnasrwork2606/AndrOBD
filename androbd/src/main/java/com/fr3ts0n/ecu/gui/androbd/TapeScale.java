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
}
