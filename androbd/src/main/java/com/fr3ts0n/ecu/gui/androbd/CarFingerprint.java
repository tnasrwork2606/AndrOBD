/*
 * Yaris Monitor - which car is this
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The fingerprint which tells one car from another on the same adapter.
 * <p>
 * The adapter address cannot tell them apart: the BMW and the Honda share one.
 * What differs is the protocol and the answers to the three supported PID
 * queries, so those are what is remembered for a car. When two computers answer
 * on CAN, only the engine computer's answer is used, so the fingerprint of a car
 * never changes with the order the answers arrive in.
 */
public final class CarFingerprint
{
	/** the engine computer's answer on 11 bit CAN */
	public static final String ENGINE_11 = "7E8";
	/** the engine computer's answer on 29 bit CAN */
	public static final String ENGINE_29 = "18DAF110";
	/** the three queries the fingerprint is built from */
	public static final int[] PIDS = {0x00, 0x20, 0x40};

	private CarFingerprint()
	{
		// static use only
	}

	/**
	 * @param protocol the protocol the adapter reported, for example "6" or "ISO 15765-4 CAN"
	 * @param answers the answer to each of the three queries, as they came back
	 * @return the fingerprint, or null when not one answer is usable
	 */
	public static String of(String protocol, String... answers)
	{
		StringBuilder out = new StringBuilder(normaliseProtocol(protocol));
		boolean any = false;
		for (int i = 0; i < PIDS.length; i++)
		{
			String answer = i < answers.length ? answers[i] : null;
			String data = engineData(answer);
			out.append('|').append(PIDS[i] < 0x10 ? "0" : "").append(Integer.toHexString(PIDS[i]))
				.append('=').append(data == null ? "-" : data);
			any |= data != null;
		}
		return any ? out.toString() : null;
	}

	/**
	 * @param protocol the protocol the adapter reported
	 * @return a short stable form: "6" for CAN 11 bit 500k, the name as it came for anything else
	 */
	public static String normaliseProtocol(String protocol)
	{
		if (protocol == null)
		{
			return "?";
		}
		String trimmed = protocol.trim();
		int at = trimmed.lastIndexOf(':');
		if (at >= 0 && at + 1 < trimmed.length())
		{
			trimmed = trimmed.substring(at + 1).trim();
		}
		return trimmed.toUpperCase(Locale.US);
	}

	/**
	 * The engine computer's data bytes for one answer, whatever else answered.
	 *
	 * @param answer the raw answer, lines separated by CR
	 * @return the data bytes as hex, or null when the engine computer did not answer
	 */
	public static String engineData(String answer)
	{
		if (answer == null)
		{
			return null;
		}
		String best = null;
		for (String line : answer.split("[\r\n]+"))
		{
			String text = line.replaceAll("\\s+", "").toUpperCase(Locale.US);
			if (text.length() < 4)
			{
				continue;
			}
			if (text.contains("NODATA") || text.contains("UNABLE") || text.contains("?"))
			{
				continue;
			}
			// with headers on, an 11 bit answer starts with 7E8, a 29 bit one with 18DAF1xx
			String sender = null;
			String data = text;
			if (text.startsWith(ENGINE_29))
			{
				sender = ENGINE_29;
				data = text.substring(ENGINE_29.length());
			}
			else if (text.startsWith(ENGINE_11) && text.length() > 3)
			{
				sender = ENGINE_11;
				data = text.substring(3);
			}
			if (sender != null)
			{
				// the length byte of an ISO-TP frame is not part of the answer
				data = stripLength(data);
				return data;
			}
			// without headers there is only one answer, and it is the engine's
			best = stripLength(text);
		}
		return best;
	}

	/** @return the data without the ISO-TP single frame length byte in front of it */
	private static String stripLength(String data)
	{
		if (data.length() > 2)
		{
			// a single frame starts with its length in one byte, 1 to 7; a data byte
			// such as the 41 of a service 01 answer is far above that
			int length = Integer.parseInt(data.substring(0, 2), 16);
			if (length >= 1 && length <= 7)
			{
				return data.substring(2);
			}
		}
		return data;
	}

	/**
	 * @param fingerprint the fingerprint of the car which just connected
	 * @param known the fingerprints remembered for the cars
	 * @return the cars which match, empty when none does
	 */
	public static List<Integer> matches(String fingerprint, List<Integer> ids, List<String> known)
	{
		List<Integer> out = new ArrayList<>();
		if (fingerprint == null)
		{
			return out;
		}
		for (int i = 0; i < ids.size() && i < known.size(); i++)
		{
			if (fingerprint.equalsIgnoreCase(known.get(i)))
			{
				out.add(ids.get(i));
			}
		}
		return out;
	}
}
