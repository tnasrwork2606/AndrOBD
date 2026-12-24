/*
 * Yaris Monitor - the PIDs the demo drive answers
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import java.util.ArrayList;
import java.util.List;

/**
 * The PIDs the demo drive gives a value for, and the answers to the supported
 * PID request which report exactly those.
 * <p>
 * The demo used to report the mask of a car it is not, so the app kept a list
 * which was missing the battery voltage, the relative throttle, the second
 * throttle sensor, the pedal and the commanded throttle. It now reports its own
 * list, so what the app polls is what the demo can answer.
 * <p>
 * A supported PID answer carries 32 bits per block of 32 PIDs, and the lowest
 * bit of a block says that the next block has PIDs too. Both are worked out
 * from the list, so a PID added to the drive can never be forgotten here.
 */
public final class DemoSupportedPids
{
	/**
	 * Every PID the demo drive answers: lamp and code count 01, load 04, coolant 05,
	 * fuel trims 06 and
	 * 07, rpm 0C, speed 0D, timing 0E, intake air 0F, mass air flow 10, throttle
	 * 11, O2 14 and 15, voltage 42, relative throttle 45, throttle B 47, pedal 49
	 * and 4A, commanded throttle 4C.
	 */
	public static final int[] PIDS = {0x01, 0x04, 0x05, 0x06, 0x07, 0x0C, 0x0D, 0x0E, 0x0F,
		0x10, 0x11, 0x14, 0x15, 0x42, 0x45, 0x47, 0x49, 0x4A, 0x4C};

	private DemoSupportedPids()
	{
		// static use only
	}

	/**
	 * @param pid a PID code
	 * @return true when the demo drive answers this PID
	 */
	public static boolean supports(int pid)
	{
		for (int played : PIDS)
		{
			if (played == pid)
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * @param obdService the service the answers belong to, 01 for live data
	 * @return the answers to the supported PID request, one per block of 32 PIDs
	 *         which holds a PID of the list
	 */
	public static String[] responses(int obdService)
	{
		List<String> answers = new ArrayList<String>();
		for (int start = 0x00; start <= 0xE0; start += 0x20)
		{
			long mask = maskOf(start);
			if (mask != 0L)
			{
				answers.add(String.format("4%X%02X%08X", obdService, start, mask));
			}
		}
		return answers.toArray(new String[answers.size()]);
	}

	/**
	 * @param start the first PID of the block, a multiple of 0x20
	 * @return the 32 bit mask of that block, 0 when it holds no PID of the list
	 */
	static long maskOf(int start)
	{
		long mask = 0L;
		for (int pid : PIDS)
		{
			if (pid > start && pid <= start + 0x20)
			{
				// bit 31 is the first PID of the block
				mask |= 0x80000000L >>> (pid - start - 1);
			}
			else if (pid > start + 0x20 && pid <= start + 0x40)
			{
				// the lowest bit says the next block has PIDs as well
				mask |= 0x1L;
			}
		}
		return mask;
	}
}
