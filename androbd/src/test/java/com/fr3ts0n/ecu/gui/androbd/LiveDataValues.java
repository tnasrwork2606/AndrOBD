/*
 * Yaris Monitor - the live values the app really holds, for the tests
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import java.util.Vector;

/**
 * His review after b14: the tests checked the computers and the filter, but never that
 * live data was really there, so a car whose rpm, speed and throttle were never asked
 * passed green. This reads the values the app itself stored, so a test can assert the
 * data and not only the command which asked for it.
 */
final class LiveDataValues
{
	/** the rpm, the speed and the throttle of a running car */
	static final int RPM = 0x0C;
	static final int SPEED = 0x0D;
	static final int THROTTLE = 0x11;

	private LiveDataValues()
	{
		// static use only
	}

	/**
	 * @param pid the PID of the live data
	 * @return the value the app holds for it, null when it holds none
	 */
	static Double value(int pid)
	{
		Vector<EcuDataItem> items = ObdProt.dataItems.getPidDataItems(ObdProt.OBD_SVC_DATA, pid);
		if (items == null)
		{
			return null;
		}
		Double found = null;
		for (EcuDataItem item : items)
		{
			if (item == null)
			{
				continue;
			}
			Object one = item.pv.get(EcuDataPv.FID_VALUE);
			if (one instanceof Number && ((Number) one).doubleValue() != 0.0)
			{
				found = Double.valueOf(((Number) one).doubleValue());
			}
		}
		return found;
	}

	/**
	 * A value left over from the run before would make a test pass which never asked
	 * for it, so every run starts from nothing.
	 *
	 * @param pid the PID of the live data
	 */
	static void clear(int pid)
	{
		Vector<EcuDataItem> items = ObdProt.dataItems.getPidDataItems(ObdProt.OBD_SVC_DATA, pid);
		if (items == null)
		{
			return;
		}
		for (EcuDataItem item : items)
		{
			if (item != null)
			{
				item.pv.put(EcuDataPv.FID_VALUE, Float.valueOf(0));
			}
		}
	}

	/** every run starts from nothing */
	static void clearAll()
	{
		clear(RPM);
		clear(SPEED);
		clear(THROTTLE);
	}

	/** @return the three values, for the message of a failure */
	static String text()
	{
		return "rpm " + value(RPM) + ", speed " + value(SPEED) + ", throttle "
			+ value(THROTTLE);
	}

	/** @return true when the car's rpm, speed and throttle are all there */
	static boolean complete()
	{
		return value(RPM) != null && value(SPEED) != null && value(THROTTLE) != null;
	}
}
