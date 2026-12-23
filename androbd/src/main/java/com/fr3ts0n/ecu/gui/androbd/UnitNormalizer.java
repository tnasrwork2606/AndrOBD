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
	/** pounds per square inch to kilopascal */
	public static final double PSI_TO_KPA = 6.894757;

	/** conversion family of a reading */
	public static final int FAMILY_NONE = 0;
	public static final int FAMILY_SPEED = 1;
	public static final int FAMILY_TEMPERATURE = 2;
	public static final int FAMILY_DISTANCE = 3;
	public static final int FAMILY_AIRFLOW = 4;
	public static final int FAMILY_PRESSURE = 5;

	/** coolant, intake air, ambient air, oil, and the four catalyst sensors */
	private static final int[] TEMPERATURE_PIDS =
		{0x05, 0x0F, 0x46, 0x5C, 0x3C, 0x3D, 0x3E, 0x3F};
	/** intake manifold, barometric and absolute pressure */
	private static final int[] PRESSURE_PIDS = {0x0B, 0x33, 0x53};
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
		for (int pressurePid : PRESSURE_PIDS)
		{
			if (pressurePid == pid)
			{
				return FAMILY_PRESSURE;
			}
		}
		return FAMILY_NONE;
	}

	/**
	 * The unit name a stored reading carries. Storage is metric, so an imperial
	 * display unit is replaced by the metric one even for readings whose value
	 * needs no conversion, such as a percentage.
	 *
	 * @param pid OBD PID
	 * @param shownUnits the unit name as displayed
	 * @param imperial true when the app is set to imperial units
	 * @return the metric unit name
	 */
	public static String metricUnits(int pid, String shownUnits, boolean imperial)
	{
		if (!imperial)
		{
			return shownUnits;
		}
		switch (familyOf(pid))
		{
			case FAMILY_SPEED:
				return "km/h";
			case FAMILY_DISTANCE:
				return "km";
			case FAMILY_TEMPERATURE:
				return "\u00B0C";
			case FAMILY_AIRFLOW:
				return "g/s";
			case FAMILY_PRESSURE:
				return "kPa";
			default:
				return shownUnits;
		}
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
			case FAMILY_PRESSURE:
				return value * PSI_TO_KPA;
			default:
				return value;
		}
	}
}
