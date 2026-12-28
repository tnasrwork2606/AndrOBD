/*
 * Yaris Monitor - the answers to 0100, 0120 and 0140, per computer
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * What each computer answered when it was asked which PIDs it supports.
 * <p>
 * The three answers together, with the protocol, are the fingerprint which tells
 * one car from another on the same adapter. They are kept per address, so the
 * engine computer's answers can be used alone and the order the computers answer
 * in cannot change the fingerprint.
 */
public final class SupportedPids
{
	/** pid → address → the 8 hex digits of that answer */
	private static final Map<Integer, Map<String, String>> ANSWERS =
		new TreeMap<Integer, Map<String, String>>();

	/** the address of the computer which was detected last, upper case hex */
	private static volatile String lastAddress = "";

	private SupportedPids()
	{
		// static use only
	}

	/** a new connection starts from nothing */
	public static void reset()
	{
		synchronized (ANSWERS)
		{
			ANSWERS.clear();
		}
		lastAddress = "";
	}

	/** @param address the address of the computer which answered the detection */
	public static void setLastAddress(String address)
	{
		lastAddress = address == null ? "" : address.toUpperCase(Locale.US);
	}

	/** @return the address of the computer which answered the detection, may be empty */
	public static String getLastAddress()
	{
		return lastAddress;
	}

	/**
	 * @param pid the query, 0x00, 0x20 or 0x40
	 * @param address the computer which answered, may be empty
	 * @param bitmask the 32 bit answer
	 */
	public static void note(int pid, String address, long bitmask)
	{
		String key = address == null ? "" : address.toUpperCase(Locale.US);
		String value = String.format(Locale.US, "%08X", Long.valueOf(bitmask & 0xFFFFFFFFL));
		synchronized (ANSWERS)
		{
			Map<String, String> byAddress = ANSWERS.get(Integer.valueOf(pid));
			if (byAddress == null)
			{
				byAddress = new TreeMap<String, String>();
				ANSWERS.put(Integer.valueOf(pid), byAddress);
			}
			byAddress.put(key, value);
		}
	}

	/**
	 * @param pid the query
	 * @param address the computer, or empty for the answers which came without one
	 * @return the answer as eight hex digits, or null when that computer did not answer
	 */
	public static String answer(int pid, String address)
	{
		String key = address == null ? "" : address.toUpperCase(Locale.US);
		synchronized (ANSWERS)
		{
			Map<String, String> byAddress = ANSWERS.get(Integer.valueOf(pid));
			return byAddress == null ? null : byAddress.get(key);
		}
	}

	/** @return true when at least one of the three answers is known */
	public static boolean any()
	{
		synchronized (ANSWERS)
		{
			for (Map<String, String> byAddress : ANSWERS.values())
			{
				if (!byAddress.isEmpty())
				{
					return true;
				}
			}
		}
		return false;
	}
}
