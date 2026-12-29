/*
 * Yaris Monitor - the answer lines of each computer kept apart and put back together
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * His K5: with the headers on, the answer lines of two computers arrive mixed, and a
 * long answer (the VIN, the calibration ID) is split over several lines. This keeps
 * one running answer per sender address, so the lines of one computer never end up
 * in the answer of another, and hands an answer back when it is complete.
 * <p>
 * A line without a header (K-line, or CAN with the headers off) is handed back
 * exactly as it arrives, with no address: the caller keeps the old path for it.
 */
public final class CanAnswerAssembler
{
	/** what is known of the answer one computer is sending right now */
	private static final class Running
	{
		StringBuilder data = new StringBuilder();
		int expected = -1;
	}

	/** one running answer per sender address */
	private final Map<String, Running> running = new HashMap<>();

	/** the last answer handed back */
	private CanFrames last;

	/** the address of the last complete answer */
	public String lastAddress()
	{
		return last == null ? null : last.address;
	}

	/** forget everything, for a new connection */
	public void reset()
	{
		running.clear();
		last = null;
	}

	/**
	 * @param line one answer line as the adapter sends it
	 * @param service the service the answer belongs to
	 * @return the complete answer, or null while the lines of it are still arriving
	 */
	public CanFrames accept(String line, int service)
	{
		CanFrames frame = CanFrames.parse(line, service);
		if (frame.address == null)
		{
			// no header: the line is an answer of its own, exactly as before
			last = frame;
			return frame;
		}
		String text = payloadHex(line, frame);
		if (text.isEmpty())
		{
			// a line which carries no frame content says nothing about the answer
			return null;
		}
		int type = Integer.parseInt(text.substring(0, 1), 16);
		switch (type)
		{
			case 0x0:
			{
				// single frame: the length is in the second nibble
				int length = Integer.parseInt(text.substring(1, 2), 16) * 2;
				running.remove(frame.address);
				String data = text.substring(2, Math.min(text.length(), 2 + length));
				last = CanFrames.of(frame.address, data, service);
				return last;
			}
			case 0x1:
			{
				// first frame: the whole length is in the three nibbles after the type
				if (text.length() < 4)
				{
					return null;
				}
				int length = Integer.parseInt(text.substring(1, 4), 16);
				Running run = new Running();
				run.expected = length * 2;
				run.data.append(text.substring(4));
				running.put(frame.address, run);
				return complete(frame.address, run, service);
			}
			case 0x2:
			{
				// a continuation line belongs to the answer of its own address only
				Running run = running.get(frame.address);
				if (run == null)
				{
					// a continuation without its first frame is dropped: it cannot be
					// put anywhere without mixing it into another answer
					return null;
				}
				run.data.append(text.substring(2));
				return complete(frame.address, run, service);
			}
			default:
				// flow control and anything else is not an answer
				return null;
		}
	}

	private CanFrames complete(String address, Running run, int service)
	{
		if (run.data.length() < run.expected)
		{
			return null;
		}
		String data = run.data.substring(0, run.expected);
		running.remove(address);
		last = CanFrames.of(address, data, service);
		return last;
	}

	/**
	 * @param line the answer line
	 * @param frame the same line already split up
	 * @return the frame bytes of the line, without the address and the frame length
	 */
	private static String payloadHex(String line, CanFrames frame)
	{
		String text = line.trim().toUpperCase(Locale.US).replace(" ", "");
		// the address is the first word of the line
		if (frame.address == null || text.length() <= frame.address.length())
		{
			return "";
		}
		String rest = text.substring(frame.address.length());
		// a single frame repeats its length in the byte before the frame content; that
		// byte is already the frame's own length, so it is kept for the type reading
		return rest;
	}
}
