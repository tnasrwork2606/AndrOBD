/*
 * Yaris Monitor - the names and units of the graph's "All values" window
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import java.util.Locale;
import java.util.Map;
import java.util.Vector;

/**
 * His point 2: the "All values" window of the trip graph wrote "PID 1F" where it had
 * no name of its own. The labels and units are in the PID table, so they are used
 * there - for the Variables list, the graph strips and the CSV too, because they all
 * ask this class.
 * <p>
 * The app's own names still win where it has one, because those are the words he
 * already reads on the graph ("Engine speed", not "Engine RPM"); PID 01 is the
 * exception, because its two values are saved under the same PID and offset, so a
 * series built from a trip holds both and gets one name which is true for both.
 */
final class GraphNames
{
	/** PID 01 carries the lamp and the stored code count */
	static final int PID_LAMP_AND_CODES = 0x01;

	/**
	 * His answer on PID 01: both values are saved under the same PID and offset, for old
	 * and new trips alike, so the row in the graph, the Variables list, the strips and
	 * the CSV gets one name which is true for both. The live data page keeps its two
	 * rows, "Lamp: on/off" and "Stored codes: n", because there they really are two
	 * values.
	 */
	static final String LAMP_AND_CODES = "Lamp and codes";

	/** the name of a row which mixes several values of one PID and offset */
	static final String SELF_TEST = "Self test status";

	private GraphNames()
	{
	}

	/**
	 * @param pid the PID
	 * @param ofs the offset inside the answer, which tells the two values of a PID apart
	 * @param own the app's own names, by PID
	 * @return the name to show, never empty
	 */
	static String nameOf(int pid, int ofs, Map<Integer, String> own)
	{
		if (pid == PID_LAMP_AND_CODES && ofs == 0)
		{
			return LAMP_AND_CODES;
		}
		if (rowsAt(pid, ofs) > 1)
		{
			/* his second fix after cee5254b: several values share this PID and offset, so
			   the series holds all of them and the name of the first one is not true */
			return SELF_TEST;
		}
		if (own != null)
		{
			String mine = own.get(Integer.valueOf(pid));
			if (mine != null && mine.length() > 0)
			{
				return mine;
			}
		}
		EcuDataItem item = itemAt(pid, ofs);
		if (item != null && item.label != null && item.label.trim().length() > 0)
		{
			return item.label;
		}
		return String.format(Locale.US, "PID %02X", Integer.valueOf(pid));
	}

	/**
	 * @param pid the PID
	 * @param ofs the offset inside the answer
	 * @return the unit of that row, empty when it has none
	 */
	static String unitsOf(int pid, int ofs)
	{
		EcuDataItem item = itemAt(pid, ofs);
		if (item == null || item.pv == null)
		{
			return "";
		}
		Object unit = item.pv.get(EcuDataPv.FID_UNITS);
		return unit == null ? "" : unit.toString();
	}

	/**
	 * @param pid the PID
	 * @param ofs the offset inside the answer
	 * @return how many rows of the PID table sit at that PID and offset
	 */
	static int rowsAt(int pid, int ofs)
	{
		Vector<EcuDataItem> rows = ObdProt.dataItems.getPidDataItems(0x01, pid);
		if (rows == null || rows.isEmpty())
		{
			return 0;
		}
		int count = 0;
		for (EcuDataItem item : rows)
		{
			if (item.ofs == ofs)
			{
				count++;
			}
		}
		return count;
	}

	/**
	 * @param pid the PID
	 * @param ofs the offset inside the answer
	 * @return the row of the PID table which carries that offset, or null
	 */
	private static EcuDataItem itemAt(int pid, int ofs)
	{
		Vector<EcuDataItem> rows = ObdProt.dataItems.getPidDataItems(0x01, pid);
		if (rows == null || rows.isEmpty())
		{
			return null;
		}
		for (EcuDataItem item : rows)
		{
			if (item.ofs == ofs)
			{
				return item;
			}
		}
		// a PID whose rows are all at offset 0: the first row is the one shown
		return ofs == 0 ? rows.firstElement() : null;
	}
}
