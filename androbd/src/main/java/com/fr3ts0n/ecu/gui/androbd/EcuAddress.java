/*
 * Yaris Monitor - which computer sent a line
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.Locale;

/**
 * One fixed form for the address of the computer which sent a line, so the same
 * computer always gives the same text whatever the adapter printed.
 * <p>
 * On K-line there is no address, and on CAN without headers the address is not
 * in the answer: both are the empty string, which the fault table stores as ''
 * rather than NULL, because two NULLs are never equal in a UNIQUE key and the
 * same code would then be saved again and again.
 */
public final class EcuAddress
{
	/** the empty address: the sender is not known for this reading */
	public static final String UNKNOWN = "";

	private EcuAddress()
	{
		// static use only
	}

	/**
	 * @param raw the address as it came from the adapter, for example "7e8",
	 *            "7E8 ", "18 DA F1 10", or empty
	 * @return upper case hex without spaces, or the empty string when it is not known
	 */
	public static String canonical(String raw)
	{
		if (raw == null)
		{
			return UNKNOWN;
		}
		StringBuilder out = new StringBuilder(raw.length());
		for (int i = 0; i < raw.length(); i++)
		{
			char c = raw.charAt(i);
			if (c == ' ' || c == '\t' || c == ':' || c == '-')
			{
				continue;
			}
			if (Character.digit(c, 16) < 0)
			{
				// a word such as NODATA or a question mark is not an address
				return UNKNOWN;
			}
			out.append(Character.toUpperCase(c));
		}
		if (out.length() == 0)
		{
			return UNKNOWN;
		}
		return out.toString().toUpperCase(Locale.US);
	}

	/** @return true when that address is known */
	public static boolean known(String address)
	{
		return address != null && address.length() > 0;
	}

	/**
	 * Which row a code belongs to. A code seen without an address and later with
	 * one is the same code: the row without the address takes the address instead
	 * of a second row appearing.
	 *
	 * @param stored the address already stored for that code, may be empty
	 * @param seen the address of this reading, may be empty
	 * @return the address the row should have afterwards
	 */
	public static String merge(String stored, String seen)
	{
		String old = canonical(stored);
		String now = canonical(seen);
		if (!known(old))
		{
			return now;
		}
		return old;
	}
}
