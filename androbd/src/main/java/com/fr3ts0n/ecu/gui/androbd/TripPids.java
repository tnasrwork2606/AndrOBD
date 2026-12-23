/*
 * Yaris Monitor - the PIDs a trip needs
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * A trip needs its own readings no matter what else is on screen.
 * <p>
 * When items are picked for a chart or a dashboard, upstream limits the polling
 * to those items. If the picked items do not include RPM, the trip rules stop
 * seeing the engine and can close a trip that is still running. So while a trip
 * is being recorded the trip PIDs are always requested together with the picked
 * ones.
 */
public final class TripPids
{
	/** coolant, rpm, speed, mass air flow, throttle A, relative throttle, throttle B */
	public static final int[] REQUIRED = {0x05, 0x0C, 0x0D, 0x10, 0x11, 0x45, 0x47};

	private TripPids()
	{
		// static use only
	}

	/**
	 * @param pid a PID code
	 * @return true when a trip needs this PID
	 */
	public static boolean isRequired(int pid)
	{
		for (int required : REQUIRED)
		{
			if (required == pid)
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * The picked PIDs plus every PID a trip needs, sorted and without duplicates.
	 *
	 * @param selected the PIDs the user picked, may be null or empty
	 * @return the PIDs to request while recording
	 */
	public static int[] merge(int[] selected)
	{
		java.util.TreeSet<Integer> all = new java.util.TreeSet<Integer>();
		if (selected != null)
		{
			for (int pid : selected)
			{
				all.add(Integer.valueOf(pid));
			}
		}
		for (int pid : REQUIRED)
		{
			all.add(Integer.valueOf(pid));
		}
		int[] merged = new int[all.size()];
		int i = 0;
		for (Integer pid : all)
		{
			merged[i++] = pid.intValue();
		}
		return merged;
	}
}
