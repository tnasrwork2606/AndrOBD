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
		return rows(null);
	}

	/**
	 * @param detected the addresses the detection found, or null when they are not
	 *                 known here; a computer which answered nothing still gets a row,
	 *                 so the page can say "No answer" under its name
	 * @return one row per computer, engine first
	 */
	static List<Row> rows(java.util.Set<Integer> detected)
	{
		List<Row> out = new ArrayList<Row>();
		java.util.List<String> addresses = new ArrayList<String>(ObdProt.getVehicleInfoAddresses());
		if (detected != null)
		{
			for (Integer one : detected)
			{
				String text = addressText(one.intValue());
				if (!addresses.contains(text))
				{
					addresses.add(text);
				}
			}
		}
		/* His K5 review, item 8: an answer stored without an address and the engine
		   address are the same computer, not two. With one computer the page keeps the
		   list of today, so the empty address is dropped when a real one is there. */
		if (addresses.contains("") && addresses.size() > 1)
		{
			addresses.remove("");
		}
		java.util.Collections.sort(addresses, new java.util.Comparator<String>()
		{
			@Override
			public int compare(String one, String other)
			{
				boolean first = ObdProt.isEngineAddress(one);
				boolean second = ObdProt.isEngineAddress(other);
				return first == second ? String.valueOf(one).compareTo(String.valueOf(other))
					: (first ? -1 : 1);
			}
		});
		for (String address : addresses)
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
				readable(text(address, PID_VIN)), readable(text(address, PID_CALIBRATION)),
				lamp));
		}
		return out;
	}

	/**
	 * @param address the address of a computer
	 * @return the address as the detection writes it: three hex digits on 11 bit,
	 *         eight on 29 bit
	 */
	static String addressText(int address)
	{
		return address > 0x7FF ? String.format("%08X", Integer.valueOf(address))
			: String.format("%03X", Integer.valueOf(address));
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
	/**
	 * His K5 review, item 9: the VIN and the calibration ID are written as ASCII on
	 * the wire and arrive here as hex, so "57424131" was shown instead of "WBA1".
	 * A payload which is not printable text is shown exactly as it arrived.
	 *
	 * @param hex the item as hex text
	 * @return the text it stands for, or the hex itself when it is not text
	 */
	static String readable(String hex)
	{
		if (hex == null || hex.isEmpty() || hex.length() % 2 != 0)
		{
			return hex == null ? "" : hex;
		}
		StringBuilder out = new StringBuilder(hex.length() / 2);
		for (int i = 0; i < hex.length(); i += 2)
		{
			int value;
			try
			{
				value = Integer.parseInt(hex.substring(i, i + 2), 16);
			}
			catch (NumberFormatException notHex)
			{
				return hex;
			}
			if (value < 0x20 || value > 0x7E)
			{
				// not printable: this is not a text item, so it is left as it came
				return hex;
			}
			out.append((char) value);
		}
		return out.toString();
	}

	private static String text(String address, int pid)
	{
		String payload = ObdProt.getVehicleInfo(address, pid);
		if (payload == null && address != null && !address.isEmpty())
		{
			// his item 8: a value which arrived before the address was known sits
			// under the empty address, and it belongs to this one computer
			payload = ObdProt.getVehicleInfo("", pid);
		}
		if (payload == null)
		{
			return "";
		}
		// the item count is already taken out; what is left is the item as hex text
		return payload;
	}
}
