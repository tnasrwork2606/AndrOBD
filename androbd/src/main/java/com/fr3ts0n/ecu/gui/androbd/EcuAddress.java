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

	/** the engine computer on an 11 bit bus */
	public static final String ENGINE_11 = "7E8";
	/** the engine computer on a 29 bit bus, the one most cars use */
	public static final String ENGINE_29 = "18DAF110";

	/**
	 * His A after b14: one rule for the engine's address everywhere. The Honda's engine is
	 * 18DAF111, which no fixed list knows, so a car with 18DAF111 and 18DAF11D had no
	 * engine address at all, no fingerprint, no question, and its trip was saved under the
	 * car which had been chosen before.
	 *
	 * @param addresses the addresses the detection found, in any order
	 * @return 7E8 when it is there, else 18DAF110, else the lowest address, else empty
	 */
	public static String engine(java.util.Collection<String> addresses)
	{
		if (addresses == null || addresses.isEmpty())
		{
			return UNKNOWN;
		}
		java.util.TreeSet<String> sorted = new java.util.TreeSet<String>();
		for (String one : addresses)
		{
			String text = canonical(one);
			/* only a real address counts: two digits on a K-line answer, three on an 11 bit
			   bus, eight on a 29 bit bus. A parser which left the length byte on gives
			   "7E806", and that is not a computer, so it must not become the engine. */
			if (text.length() == 2 || text.length() == 3 || text.length() == 8)
			{
				sorted.add(text);
			}
		}
		if (sorted.isEmpty())
		{
			return UNKNOWN;
		}
		if (sorted.contains(ENGINE_11))
		{
			return ENGINE_11;
		}
		if (sorted.contains(ENGINE_29))
		{
			return ENGINE_29;
		}
		// no known engine address among them: the lowest, so the app still listens to one
		return lowest(sorted);
	}

	/**
	 * @param sorted addresses in text order
	 * @return the lowest one as a number, so 18DAF111 comes before 18DAF11D
	 */
	private static String lowest(java.util.TreeSet<String> sorted)
	{
		String best = null;
		long bestValue = Long.MAX_VALUE;
		for (String one : sorted)
		{
			try
			{
				long value = Long.parseLong(one, 16);
				if (value < bestValue)
				{
					bestValue = value;
					best = one;
				}
			}
			catch (NumberFormatException notHex)
			{
				if (best == null)
				{
					best = one;
				}
			}
		}
		return best == null ? sorted.first() : best;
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
