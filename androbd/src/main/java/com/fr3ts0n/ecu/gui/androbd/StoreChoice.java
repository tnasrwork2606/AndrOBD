/*
 * Yaris Monitor - which database a screen works on
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Demo data and real data live in two separate databases and must never be
 * mixed. A screen therefore has to know which one to open.
 * <p>
 * While a recorder is running, the recorder decides: it is either recording a
 * demo or a real connection. When nothing is running, the selected medium says
 * which database the next recording will use, so the screens already show it.
 */
public final class StoreChoice
{
	private StoreChoice()
	{
		// static use only
	}

	/**
	 * @param serviceRunning a trip recorder is running
	 * @param runningDemo that recorder is recording demo data
	 * @param demoMedium the selected connection medium is Demo
	 * @return true when the screen must use the demo database
	 */
	public static boolean useDemoStore(boolean serviceRunning, boolean runningDemo,
	                                   boolean demoMedium)
	{
		if (serviceRunning)
		{
			return runningDemo;
		}
		return demoMedium;
	}
}
