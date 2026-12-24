/*
 * Yaris Monitor - a round dial scale
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * A dial that sweeps 270 degrees from the bottom left. Plain Java, so the angle
 * of a value can be tested without a phone.
 */
public final class GaugeScale
{
	/** where the sweep starts: bottom left, in canvas degrees (0 is 3 o'clock) */
	public static final float START_DEGREES = 135f;
	/** how far the sweep runs */
	public static final float SWEEP_DEGREES = 270f;

	private final double min;
	private final double max;

	public GaugeScale(double min, double max)
	{
		this.min = min;
		this.max = Math.max(min + 1.0, max);
	}

	public double getMin()
	{
		return min;
	}

	public double getMax()
	{
		return max;
	}

	/** @return the angle of the lowest value, where a needle rests */
	public float restAngle()
	{
		return START_DEGREES;
	}

	/**
	 * @param value the reading
	 * @return the needle angle in canvas degrees, clamped to the dial
	 */
	public float angleFor(double value)
	{
		if (Double.isNaN(value))
		{
			return restAngle();
		}
		double clamped = Math.max(min, Math.min(max, value));
		float fraction = (float) ((clamped - min) / (max - min));
		return START_DEGREES + SWEEP_DEGREES * fraction;
	}

	/**
	 * @param angle an angle in canvas degrees
	 * @return the value the angle points at, clamped to the dial
	 */
	public double valueFor(float angle)
	{
		float fraction = (angle - START_DEGREES) / SWEEP_DEGREES;
		if (fraction < 0f)
		{
			fraction = 0f;
		}
		if (fraction > 1f)
		{
			fraction = 1f;
		}
		return min + (max - min) * fraction;
	}

	/**
	 * @param value a reading
	 * @return true when the reading is outside the dial
	 */
	public boolean isOutOfRange(double value)
	{
		return Double.isNaN(value) || value < min || value > max;
	}
}
