/*
 * Yaris Monitor - a PID the car refuses is skipped and asked again later
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import java.util.HashMap;
import java.util.Map;

/**
 * His point 1 after b14: one refused request stopped everything, because NRC 0x22
 * has REACT.CANCEL, which switched the service off and cleared the lists. A negative
 * answer to a live request for one PID now only skips that PID: it is asked again
 * after thirty seconds, and after three refusals only every five minutes. A new
 * connection forgets every refusal.
 */
public final class RefusedPids
{
	/** how long a refused PID waits before it is asked again */
	public static final long FIRST_WAIT_MS = 30_000L;

	/** how long it waits once it has been refused this often */
	public static final long LATER_WAIT_MS = 300_000L;

	/** from this many refusals on, the long wait is used */
	public static final int REFUSALS_BEFORE_LATER = 3;

	/** refusals and the next moment it may be asked, by PID */
	private final Map<Integer, long[]> state = new HashMap<Integer, long[]>();

	/**
	 * @param pid the refused PID
	 * @param now the moment of the refusal
	 */
	public synchronized void note(int pid, long now)
	{
		Integer key = Integer.valueOf(pid);
		long[] one = state.get(key);
		if (one == null)
		{
			one = new long[] {0L, 0L};
			state.put(key, one);
		}
		one[0]++;
		one[1] = now + (one[0] >= REFUSALS_BEFORE_LATER ? LATER_WAIT_MS : FIRST_WAIT_MS);
	}

	/**
	 * @param pid the PID
	 * @param now the moment
	 * @return true when that PID may be asked now
	 */
	public synchronized boolean mayAsk(int pid, long now)
	{
		long[] one = state.get(Integer.valueOf(pid));
		return one == null || now >= one[1];
	}

	/**
	 * @param pid the PID
	 * @return how many times the car refused it since this connection began
	 */
	public synchronized int refusals(int pid)
	{
		long[] one = state.get(Integer.valueOf(pid));
		return one == null ? 0 : (int) one[0];
	}

	/** a new connection forgets every refusal */
	public synchronized void clear()
	{
		state.clear();
	}
}
