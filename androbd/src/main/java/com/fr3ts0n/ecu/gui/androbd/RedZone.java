/*
 * Yaris Monitor - the red zone of the RPM dial
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * The red zone is a user setting: off by default, otherwise 4000 to 7000 rpm.
 */
public final class RedZone
{
	/** the lowest setting a user can choose */
	public static final int MIN_RPM = 4000;
	/** the highest setting a user can choose */
	public static final int MAX_RPM = 7000;
	/** the setting which means there is no red zone */
	public static final int OFF = 0;

	private RedZone()
	{
		// static use only
	}

	/**
	 * @param setting the stored setting, 0 or 4000 to 7000
	 * @return a valid setting, OFF when the stored one is not usable
	 */
	public static int normalize(int setting)
	{
		if (setting < MIN_RPM || setting > MAX_RPM)
		{
			return OFF;
		}
		// round to the nearest thousand, which is what the dial shows
		int rounded = Math.round(setting / 1000f) * 1000;
		return Math.max(MIN_RPM, Math.min(MAX_RPM, rounded));
	}

	/**
	 * @param setting the stored setting
	 * @return true when a red zone is drawn
	 */
	public static boolean isActive(int setting)
	{
		return normalize(setting) != OFF;
	}

	/**
	 * @param setting the stored setting
	 * @return the rpm the red zone starts at, 0 when it is off
	 */
	public static int startRpm(int setting)
	{
		return normalize(setting);
	}

	/**
	 * @param setting the stored setting
	 * @param rpm the current reading
	 * @return true when the needle is inside the red zone
	 */
	public static boolean isInside(int setting, double rpm)
	{
		int start = startRpm(setting);
		return start != OFF && !Double.isNaN(rpm) && rpm >= start;
	}
}
