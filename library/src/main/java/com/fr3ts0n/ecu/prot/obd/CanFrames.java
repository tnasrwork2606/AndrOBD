/*
 * Yaris Monitor - one CAN answer line, split into the computer that sent it and its data
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import java.util.Locale;

/**
 * His K5: on CAN two computers answer, and their lines arrive mixed.
 * <p>
 * With the headers on, every answer line carries the address of the computer which
 * sent it: three hex digits on 11 bit ("7E8"), eight on 29 bit ("18DAF110"), then
 * the frame length, then the payload. This reads that line into the address, the
 * number of items a service 09 answer announces and the payload itself, so the
 * page can show each computer on its own instead of one mixed text.
 * <p>
 * A K-line answer has no such header: it is passed through with no address, and
 * the caller keeps the old path for it.
 */
public final class CanFrames
{
	/** the computer which sent the line, or null when the line has no header */
	public final String address;
	/** the payload bytes after the header, without the length byte */
	public final byte[] payload;
	/** the number of items a service 09 answer announces, -1 when it announces none */
	public final int itemCount;

	private CanFrames(String address, byte[] payload, int itemCount)
	{
		this.address = address;
		this.payload = payload;
		this.itemCount = itemCount;
	}

	/** @return true when this line carries the address of the sending computer */
	public static boolean hasHeader(String line)
	{
		return addressOf(line) != null;
	}

	/**
	 * @param line one answer line as the adapter sends it
	 * @return the address of the computer which sent it, or null when it carries none
	 */
	public static String address(String line)
	{
		return addressOf(line);
	}

	/**
	 * @param line one answer line as the adapter sends it
	 * @return its payload as hex text, without the address and the frame length byte
	 */
	public static String payloadHex(String line)
	{
		byte[] data = parse(line, -1).payload;
		StringBuilder out = new StringBuilder(data.length * 2);
		for (byte one : data)
		{
			out.append(String.format("%02X", one & 0xFF));
		}
		return out.toString();
	}

	/**
	 * The adapter writes the address as its own word in front of the frame: three
	 * hex digits on 11 bit, eight on 29 bit, then a space and the frame.
	 *
	 * @param line one answer line
	 * @return the address, or null when the line carries none
	 */
	private static String addressOf(String line)
	{
		if (line == null)
		{
			return null;
		}
		String text = line.trim().toUpperCase(Locale.US);
		int space = -1;
		for (int i = 0; i < text.length(); i++)
		{
			if (text.charAt(i) == ' ')
			{
				space = i;
				break;
			}
		}
		if (space <= 0 || space >= text.length() - 1)
		{
			return null;
		}
		String first = text.substring(0, space);
		if (first.length() != 3 && first.length() != 8)
		{
			return null;
		}
		for (int i = 0; i < first.length(); i++)
		{
			if (!isHex(first.charAt(i)))
			{
				return null;
			}
		}
		return first;
	}

	/**
	 * @param line one answer line as the adapter sends it
	 * @param service the service the answer belongs to
	 * @return the line split up; a line without a header keeps no address
	 */
	public static CanFrames parse(String line, int service)
	{
		String address = addressOf(line);
		String text = normalise(line);
		if (address == null)
		{
			byte[] data = bytes(text);
			return new CanFrames(null, data, countOf(data, service));
		}
		// the address is the first word of the line, so it is exactly its length
		String rest = text.substring(address.length());
		byte[] framed = bytes(rest);
		byte[] data;
		if (framed.length > 0 && framed[0] == (byte) (framed.length - 1))
		{
			// the first byte is the length of what follows, as the adapter sends it
			data = new byte[framed.length - 1];
			System.arraycopy(framed, 1, data, 0, data.length);
		}
		else
		{
			data = framed;
		}
		return new CanFrames(address, data, countOf(data, service));
	}

	/**
	 * @param data the payload of the answer
	 * @param service the service it belongs to
	 * @return the number of items the answer announces, or -1
	 */
	static int countOf(byte[] data, int service)
	{
		if (data == null || data.length < 3)
		{
			return -1;
		}
		int answerService = data[0] & 0xFF;
		if (answerService != (service + 0x40))
		{
			return -1;
		}
		if (service != ObdProt.OBD_SVC_VEH_INFO && service != ObdProt.OBD_SVC_MON_RESULT)
		{
			// only 09 and 06 announce their number of items in the first byte
			return -1;
		}
		return data[2] & 0xFF;
	}

	/**
	 * @param data the payload of the answer
	 * @param service the service it belongs to
	 * @return the payload without the announced item count, ready to be parsed
	 */
	public static byte[] withoutCount(byte[] data, int service)
	{
		if (countOf(data, service) < 0)
		{
			return data;
		}
		// the service and the PID stay, the count byte goes, the data follows it
		byte[] rest = new byte[data.length - 1];
		System.arraycopy(data, 0, rest, 0, 2);
		System.arraycopy(data, 3, rest, 2, data.length - 3);
		return rest;
	}

	/**
	 * @param payloadHex the payload of an answer as the protocol holds it, hex digits
	 * @param service the service it belongs to
	 * @return the number of items the answer announces, or -1
	 */
	public static int countInHex(String payloadHex, int service)
	{
		return countOf(bytes(normalise(payloadHex)), service);
	}

	/**
	 * His K5: the protocol hands the bytes after the service and the PID to the parse,
	 * and on CAN the first of them is the number of items. This drops that byte.
	 *
	 * @param payloadHex the bytes after the service and the PID, hex digits
	 * @return the same bytes without the leading item count
	 */
	public static String withoutLeadingCountHex(String payloadHex)
	{
		if (payloadHex == null || payloadHex.length() < 4)
		{
			return payloadHex;
		}
		return payloadHex.substring(2);
	}

	/**
	 * @param payloadHex the payload of an answer as the protocol holds it, hex digits
	 * @param service the service it belongs to
	 * @return the same payload without the announced item count, ready to be parsed
	 */
	public static String withoutCountHex(String payloadHex, int service)
	{
		String text = normalise(payloadHex);
		if (countInHex(text, service) < 0 || text.length() < 6)
		{
			return payloadHex;
		}
		// the count byte is the third one: service, PID, count, then the data
		return text.substring(0, 4) + text.substring(6);
	}


	/**
	 * @param address the computer which sent the answer
	 * @param payloadHex the payload of the whole answer, hex digits
	 * @param service the service it belongs to
	 * @return the answer, with the number of items it announces when it announces one
	 */
	public static CanFrames of(String address, String payloadHex, int service)
	{
		byte[] data = bytes(normalise(payloadHex));
		return new CanFrames(address, data, countOf(data, service));
	}

	private static String normalise(String line)
	{
		if (line == null)
		{
			return "";
		}
		return line.trim().toUpperCase(Locale.US).replace(" ", "");
	}

	private static boolean isHex(char one)
	{
		return (one >= '0' && one <= '9') || (one >= 'A' && one <= 'F');
	}

	private static byte[] bytes(String hex)
	{
		int length = hex.length() / 2;
		byte[] out = new byte[length];
		for (int i = 0; i < length; i++)
		{
			out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
		}
		return out;
	}
}
