/*
 * Yaris Monitor - turns an OBD answer into trip readings
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import java.util.ArrayList;
import java.util.List;
import java.util.Vector;

/**
 * Reads the fresh values of an answered PID and brings them back to metric.
 * <p>
 * This is plain Java on purpose: the whole path from the raw answer text to a
 * stored reading can be tested without a phone, and a test drives the real
 * protocol class to fill the values.
 * <p>
 * The data items are kept per service, so the lookup has to name the service.
 * A freeze frame answer (service 02) is not a live reading and never becomes
 * one.
 */
public final class ReadingExtractor
{
	/** one reading taken from a fresh answer */
	public static final class Reading
	{
		public final int pid;
		public final int ofs;
		public final double metricValue;
		public final String mnemonic;
		public final String metricUnits;

		Reading(int pid, int ofs, double metricValue, String mnemonic, String metricUnits)
		{
			this.pid = pid;
			this.ofs = ofs;
			this.metricValue = metricValue;
			this.mnemonic = mnemonic;
			this.metricUnits = metricUnits;
		}
	}

	private ReadingExtractor()
	{
		// static use only
	}

	/**
	 * @param service service which answered the PID
	 * @param pid the answered PID
	 * @param imperial true when the screen is set to imperial units
	 * @return the readings of that answer, empty when it is not live data
	 */
	public static List<Reading> extract(int service, int pid, boolean imperial)
	{
		List<Reading> readings = new ArrayList<Reading>();
		if (service != ObdProt.OBD_SVC_DATA)
		{
			// freeze frame, test control and everything else is not a trip reading
			return readings;
		}
		Vector<EcuDataItem> items = ObdProt.dataItems.getPidDataItems(service, pid);
		if (items == null)
		{
			return readings;
		}
		for (EcuDataItem item : items)
		{
			if (item == null || item.pv == null)
			{
				continue;
			}
			Object value = item.pv.get(EcuDataPv.FIELDS[EcuDataPv.FID_VALUE]);
			if (!(value instanceof Number))
			{
				continue;
			}
			double shown = ((Number) value).doubleValue();
			Object mnemonic = item.pv.get(EcuDataPv.FID_MNEMONIC);
			Object units = item.pv.get(EcuDataPv.FIELDS[EcuDataPv.FID_UNITS]);
			readings.add(new Reading(pid, item.ofs,
				UnitNormalizer.toMetric(pid, shown, imperial),
				(mnemonic == null) ? null : String.valueOf(mnemonic),
				(units == null) ? null : UnitNormalizer.metricUnits(pid, String.valueOf(units), imperial)));
		}
		return readings;
	}
}
