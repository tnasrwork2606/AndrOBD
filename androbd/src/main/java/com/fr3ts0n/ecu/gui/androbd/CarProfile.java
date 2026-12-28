/*
 * Yaris Monitor - what belongs to which car
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The few things which are true of one car and not of another.
 * <p>
 * The throttle sensor difference is the first: the 1.10 V and 0.80 V ends of the
 * curve belong to the Yaris. On the Honda the same two readings give 0.39 V and
 * 0.56 V, which means nothing, so the difference is not shown for it and its two
 * readings are not asked for together.
 */
public final class CarProfile
{
	/** the first car, the Yaris */
	public static final long YARIS = 1L;

	private CarProfile()
	{
		// static use only
	}

	/**
	 * @param carId the car
	 * @return true when the throttle sensor difference means something on it
	 */
	public static boolean hasThrottleSensorDifference(long carId)
	{
		return carId == YARIS;
	}
}
