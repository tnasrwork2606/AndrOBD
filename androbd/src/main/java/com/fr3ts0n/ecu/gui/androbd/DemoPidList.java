/*
 * Yaris Monitor - the PID list demo data plays
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ObdProt;

/**
 * Demo data plays whatever the app polls. When the recorder starts live data by
 * itself, the list has to become the same one the OBD Data menu sets: the
 * selection merged with the trip readings, so mass air flow and the second
 * throttle reading are there in both ways.
 */
public final class DemoPidList
{
	private DemoPidList()
	{
		// static use only
	}

	/**
	 * @param supportedCodes the PIDs the demo reported as supported
	 * @return true when the list was applied, false while the demo has not
	 *         reported its supported PIDs yet
	 */
	public static boolean loadIfSupported(int[] supportedCodes)
	{
		if (supportedCodes == null || supportedCodes.length == 0)
		{
			return false;
		}
		ObdProt.setFixedPid(TripPids.merge(ObdProt.getFixedPidCodes()));
		return true;
	}
}
