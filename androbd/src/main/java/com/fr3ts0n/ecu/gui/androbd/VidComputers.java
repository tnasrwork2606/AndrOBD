/*
 * Yaris Monitor - the vehicle info page with more than one computer on the bus
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.pvs.PvList;

import java.util.List;

/**
 * His K5: with two computers on the bus the vehicle info of one overwrote the
 * other's. This builds the page's list with one block per computer, the engine
 * first, each under its own name; a computer which did not answer says so and the
 * page carries on with the next one.
 */
final class VidComputers
{
	/** what the page says under a computer which reported nothing */
	static final String NO_ANSWER = "No answer";

	/**
	 * His K5 review, item 7: the page is built when it opens, before any answer has
	 * arrived, so it used to say "No answer" everywhere. Before a computer has been
	 * asked it says that it is reading.
	 */
	static final String READING = "Reading...";

	private VidComputers()
	{
	}

	/**
	 * @param rows the computers, engine first, as ComputerRows gives them
	 * @return the list the vehicle info page shows, one block per computer
	 */
	static PvList build(List<ComputerRows.Row> rows)
	{
		return build(rows, true);
	}

	/**
	 * @param rows the computers, engine first
	 * @param everyComputerAsked true once the page has asked every computer once;
	 *                           before that an empty value means "Reading...", after
	 *                           it an empty value means "No answer"
	 * @return the list the vehicle info page shows
	 */
	static PvList build(List<ComputerRows.Row> rows, final boolean everyComputerAsked)
	{
		return build(rows, new Asked()
		{
			@Override
			public boolean was(String address)
			{
				return everyComputerAsked;
			}
		});
	}

	/** which computers this opening has already asked */
	interface Asked
	{
		/**
		 * @param address the computer, as the page names it
		 * @return true when it has been asked and may say "No answer"
		 */
		boolean was(String address);
	}

	/**
	 * His point after b14: a computer which was asked and gave no answer keeps "No
	 * answer" while the page is on screen, so the page asks per computer instead of
	 * once for the whole page.
	 *
	 * @param rows the computers, engine first
	 * @param asked which of them this opening has already asked
	 * @return the list the vehicle info page shows
	 */
	static PvList build(List<ComputerRows.Row> rows, Asked asked)
	{
		PvList list = new PvList();
		int index = 0;
		for (ComputerRows.Row row : rows)
		{
			list.put(Integer.valueOf(index), heading(index, row.name));
			index++;
			if (rows.size() == 1 && row.vin.isEmpty() && row.calibration.isEmpty()
				&& row.lamp == null)
			{
				/* His rule for the refused filter: when nothing arrived at all, the page
				   says "No answer" one time, and "Reading..." before that, instead of once
				   for every value it does not have. A named computer which stayed silent
				   keeps its own lines, so the page still says which value is missing. */
				list.put(Integer.valueOf(index),
					line(index, "", asked.was(row.address) ? NO_ANSWER : READING));
				index++;
				continue;
			}
			boolean rowAsked = asked.was(row.address);
			list.put(Integer.valueOf(index), line(index, "VIN", text(row.vin, rowAsked)));
			index++;
			list.put(Integer.valueOf(index),
				line(index, "Calibration ID", text(row.calibration, rowAsked)));
			index++;
			if (row.lamp != null)
			{
				list.put(Integer.valueOf(index), line(index, "Lamp", lampText(row.lamp)));
				index++;
			}
		}
		return list;
	}

	/**
	 * His point 8: the page says who reports the lamp, not just that it is on, and
	 * says it the way he wrote it.
	 *
	 * @param lamp the lamp the computer reported
	 * @return the sentence the Vehicle Info page shows
	 */
	static String lampText(ObdProt.LampReport lamp)
	{
		if (lamp == null)
		{
			return "";
		}
		return (lamp.lampOn ? "The computer reports the lamp on, "
			: "The computer reports the lamp off, ") + lamp.codeCount + " code(s)";
	}

	/**
	 * @param rows the computers, engine first
	 * @return true when the page has more than one computer to show
	 */
	static boolean several(List<ComputerRows.Row> rows)
	{
		return rows != null && rows.size() > 1;
	}

	private static String text(String value, boolean asked)
	{
		if (value != null && !value.isEmpty())
		{
			return value;
		}
		return asked ? NO_ANSWER : READING;
	}

	private static EcuDataPv heading(int index, String name)
	{
		EcuDataPv pv = new EcuDataPv();
		pv.put((int) EcuDataPv.FID_PID, (Object) Integer.valueOf(index));
		pv.put((int) EcuDataPv.FID_DESCRIPT, (Object) name);
		pv.put((int) EcuDataPv.FID_VALUE, (Object) "");
		return pv;
	}

	private static EcuDataPv line(int index, String name, String value)
	{
		EcuDataPv pv = new EcuDataPv();
		pv.put((int) EcuDataPv.FID_PID, (Object) Integer.valueOf(index));
		pv.put((int) EcuDataPv.FID_DESCRIPT, (Object) name);
		pv.put((int) EcuDataPv.FID_VALUE, (Object) value);
		return pv;
	}
}
