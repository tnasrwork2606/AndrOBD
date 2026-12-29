/*
 * Yaris Monitor - the computers of the car, each on its own row for the vehicle info page
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ObdProt;

import java.util.ArrayList;
import java.util.List;

/**
 * His K5: with two computers on the bus the vehicle info of one used to overwrite the
 * other's. Each computer gets a row of its own here, the engine first, with its name,
 * its VIN and its calibration ID, and its lamp when it reported one.
 */
final class ComputerRows
{
	/** the vehicle info PID of the VIN */
	static final int PID_VIN = 0x02;
	/** the vehicle info PID of the calibration ID */
	static final int PID_CALIBRATION = 0x04;

	/** one computer of the car, as the page shows it */
	static final class Row
	{
		/** the address of the computer, as the detection found it */
		final String address;
		/** the name the page shows: the engine is named, the others by address */
		final String name;
		/** the VIN it reported, empty when it reported none */
		final String vin;
		/** the calibration ID it reported, empty when it reported none */
		final String calibration;
		/** its lamp, or null when it reported none */
		final ObdProt.LampReport lamp;

		Row(String address, String name, String vin, String calibration, ObdProt.LampReport lamp)
		{
			this.address = address;
			this.name = name;
			this.vin = vin;
			this.calibration = calibration;
			this.lamp = lamp;
		}

		/** @return true when this row is the engine computer */
		boolean isEngine()
		{
			return ObdProt.isEngineAddress(address);
		}
	}

	private ComputerRows()
	{
	}

	/**
	 * @return one row per computer which answered, engine first; a car with one
	 *         computer gives one row, and a K-line answer gives the row of "7E8" free
	 *         shape with no address
	 */
	static List<Row> rows()
	{
		List<Row> out = new ArrayList<Row>();
		for (String address : ObdProt.getVehicleInfoAddresses())
		{
			ObdProt.LampReport lamp = null;
			for (ObdProt.LampReport one : ObdProt.getLampReports())
			{
				if (one.address == null ? address == null || address.isEmpty()
					: one.address.equalsIgnoreCase(address))
				{
					lamp = one;
				}
			}
			out.add(new Row(address, name(address),
				text(address, PID_VIN), text(address, PID_CALIBRATION), lamp));
		}
		return out;
	}

	/**
	 * @param address the address of a computer
	 * @return the name the page shows for it
	 */
	static String name(String address)
	{
		if (address == null || address.isEmpty())
		{
			// a K-line car has one computer and no address
			return "Engine";
		}
		if (ObdProt.isEngineAddress(address))
		{
			return "Engine (" + address + ")";
		}
		return "Computer " + address;
	}

	/**
	 * @param address the address of a computer
	 * @param pid the vehicle info PID
	 * @return the text this computer reported for that PID, empty when none
	 */
	private static String text(String address, int pid)
	{
		String payload = ObdProt.getVehicleInfo(address, pid);
		if (payload == null)
		{
			return "";
		}
		// the item count is already taken out; what is left is the item as hex text
		return payload;
	}
}
