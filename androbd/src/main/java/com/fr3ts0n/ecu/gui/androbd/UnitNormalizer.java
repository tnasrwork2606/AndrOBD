/*
 * Yaris Monitor - metric storage
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Brings a reading back to metric before it is stored.
 * <p>
 * The app can be set to imperial, and then the conversion table already turned
 * the value into mph, miles, degrees Fahrenheit or pounds per minute. Storage
 * and every calculation stay metric, so those readings are converted back on
 * the way in.
 */
public final class UnitNormalizer
{
	/** miles to kilometres */
	public static final double MILES_TO_KM = 1.609344;
	/** pounds per minute to grams per second */
	public static final double LB_PER_MIN_TO_GPS = 7.56;
	/** Fahrenheit to Celsius, scale part */
	public static final double F_TO_C_SCALE = 5.0 / 9.0;
	/** Fahrenheit to Celsius, offset part */
	public static final double F_TO_C_OFFSET = 32.0;

	/** conversion family of a reading */
	public static final int FAMILY_NONE = 0;
	public static final int FAMILY_SPEED = 1;
	public static final int FAMILY_TEMPERATURE = 2;
	public static final int FAMILY_DISTANCE = 3;
	public static final int FAMILY_AIRFLOW = 4;

	private static final int[] TEMPERATURE_PIDS = {0x05, 0x0F, 0x46, 0x5C};
	private static final int[] DISTANCE_PIDS = {0x21, 0x31};

	private UnitNormalizer()
	{
		// static use only
	}

	/**
	 * @param pid OBD PID
	 * @return the conversion family the PID belongs to
	 */
	public static int familyOf(int pid)
	{
		switch (pid)
		{
			case 0x0D:
				return FAMILY_SPEED;
			case 0x10:
				return FAMILY_AIRFLOW;
			case 0x21:
			case 0x31:
				return FAMILY_DISTANCE;
			default:
				break;
		}
		for (int temperaturePid : TEMPERATURE_PIDS)
		{
			if (temperaturePid == pid)
			{
				return FAMILY_TEMPERATURE;
			}
		}
		for (int distancePid : DISTANCE_PIDS)
		{
			if (distancePid == pid)
			{
				return FAMILY_DISTANCE;
			}
		}
		return FAMILY_NONE;
	}

	/**
	 * @param pid OBD PID
	 * @param value the value as displayed
	 * @param imperial true when the app is set to imperial units
	 * @return the value in metric units
	 */
	public static double toMetric(int pid, double value, boolean imperial)
	{
		if (!imperial || Double.isNaN(value))
		{
			return value;
		}
		switch (familyOf(pid))
		{
			case FAMILY_SPEED:
			case FAMILY_DISTANCE:
				return value * MILES_TO_KM;
			case FAMILY_TEMPERATURE:
				return (value - F_TO_C_OFFSET) * F_TO_C_SCALE;
			case FAMILY_AIRFLOW:
				return value * LB_PER_MIN_TO_GPS;
			default:
				return value;
		}
	}
}
