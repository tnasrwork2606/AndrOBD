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
		return rows(detected, false);
	}

	/**
	 * @param detected the addresses the detection found, or null when they are not
	 *                 known here
	 * @param oneComputerHeard true when the app hears one computer only, because the
	 *                         filter lets that one through: an answer stored without
	 *                         an address then belongs to it
	 * @return one row per computer, engine first
	 */
	static List<Row> rows(java.util.Set<Integer> detected, boolean oneComputerHeard)
	{
		List<Row> out = new ArrayList<Row>();
		java.util.List<String> addresses = new ArrayList<String>(ObdProt.getVehicleInfoAddresses());
		/* His rule for the refused filter: a named block is only shown when the app could
		   ask that computer alone (the filter is accepted, or the car has one computer) or
		   when the answer itself says which computer sent it - and such an answer is
		   already in the list above, under its own address. A computer the app could not
		   ask alone gets no block, and no "No answer" for a question never asked. */
		boolean namedBlocks = detected != null && (detected.size() < 2 || oneComputerHeard);
		if (detected != null && namedBlocks)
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
		/* His review point 2: a car with one computer stores an answer which arrived
		   before its address was known under the empty address, and that is the one
		   computer, so the empty row is dropped there (his K5 item 8). With more than
		   one computer the same answer cannot be given to either of them: it keeps a
		   row of its own, under a heading which names no computer. */
		boolean severalComputers = !oneComputerHeard
			&& detected != null && detected.size() > 1;
		if (addresses.isEmpty())
		{
			// nothing arrived at all: one block, without a name, which says so once
			addresses.add("");
		}
		if (addresses.contains("") && addresses.size() > 1 && !severalComputers)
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
			out.add(new Row(address, name(address, severalComputers),
				readable(text(address, PID_VIN, !severalComputers)),
				readable(text(address, PID_CALIBRATION, !severalComputers)),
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

	/** the heading of a value which cannot be given to one computer */
	static final String NOT_NAMED = "Computer not named";

	/**
	 * @param address the address of a computer
	 * @return the name the page shows for it
	 */
	static String name(String address)
	{
		return name(address, false);
	}

	/**
	 * @param address the address of a computer
	 * @param severalComputers true when the car reported more than one computer
	 * @return the name the page shows for it; an answer without an address is the
	 *         one computer of a K-line car, but with several computers it belongs to
	 *         none of them and is shown without a computer name
	 */
	static String name(String address, boolean severalComputers)
	{
		if (address == null || address.isEmpty())
		{
			// a K-line car has one computer and no address
			return severalComputers ? NOT_NAMED : "Engine";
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

	/**
	 * His C after b14: the calibration ID came out as 33373830352D524E302D4B3933300000, which
	 * is "37805-RN0-K930" and two 00 bytes at the end. The car pads its answer, so the padding
	 * is not part of the text. The VIN is padded the same way.
	 *
	 * @param payload the item as hex text
	 * @return the same item without the 00 bytes at its end
	 */
	static String withoutPadding(String payload)
	{
		if (payload == null)
		{
			return null;
		}
		String text = payload;
		while (text.length() >= 2 && text.toUpperCase(java.util.Locale.US).endsWith("00")
			&& text.length() > 2)
		{
			text = text.substring(0, text.length() - 2);
		}
		return text;
	}

	/**
	 * @param payload the item as the protocol keeps it, item count first
	 * @return the same payload without the count byte when it has one
	 */
	static String withoutCount(String payload)
	{
		if (payload == null || payload.length() < 4 || payload.length() % 2 != 0)
		{
			return payload;
		}
		int count;
		try
		{
			count = Integer.parseInt(payload.substring(0, 2), 16);
		}
		catch (NumberFormatException notHex)
		{
			return payload;
		}
		if (count < 1 || count > 0x20)
		{
			// not a plausible number of items: the payload is left as it came
			return payload;
		}
		return payload.substring(2);
	}

	private static String text(String address, int pid)
	{
		return text(address, pid, true);
	}

	/**
	 * @param address the address of a computer
	 * @param pid the vehicle info PID
	 * @param oneComputer true when the car has one computer, so a value which arrived
	 *                    before its address was known belongs to it
	 * @return the text this computer reported for that PID, empty when none
	 */
	private static String text(String address, int pid, boolean oneComputer)
	{
		String payload = ObdProt.getVehicleInfo(address, pid);
		if (payload == null && oneComputer && address != null && !address.isEmpty())
		{
			// his item 8: a value which arrived before the address was known sits
			// under the empty address, and it belongs to this one computer. With more
			// than one computer it belongs to none of them: never under the wrong one.
			payload = ObdProt.getVehicleInfo("", pid);
		}
		if (payload == null)
		{
			return "";
		}
		// his point 3 after b14: the payload still carries the item count in its first
		// byte, as the tables of pids.csv expect, so the text starts after it
		return readable(withoutPadding(withoutCount(payload)));
	}
}
