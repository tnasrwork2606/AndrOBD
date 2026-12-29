/*
 * Yaris Monitor - the expected number of answers on a CAN request
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import java.util.Locale;

/**
 * The number of answers a live request asks for.
 * <p>
 * On the BMW the rpm changed only every 2.4 to 2.8 seconds, and on the Honda the
 * graph was cut into dashes: the adapter waits for more answers after each one and
 * only gives up on its own timeout. Another app reads in 0.08 s with the same
 * adapter, so the request itself is the difference: with the expected number of
 * answers on the end ("010C1") the adapter returns after the first one.
 * <p>
 * It is tried once per connection and only where it is safe: a CAN protocol
 * (ATDPN 6 to 9), live data, and never for 0100, 0120, 0140 or 0101, which carry
 * a bit field or a lamp report rather than one reading. A missing, wrong, "?" or
 * NO DATA answer drops it for the rest of the connection, so a car which does not
 * understand the count is never slowed down by it.
 * <p>
 * A car where two computers answer the detection keeps the normal request: with
 * headers off a single counted answer cannot be attributed to the engine computer,
 * so the count could store the other computer's value. That is his Honda rule.
 */
public final class AnswerCount
{
	/** the number of answers a live request asks for */
	public static final String COUNT = "1";

	/** the adapter reported a CAN protocol on this connection */
	private boolean can;
	/** the protocol text it reported, so a change is noticed */
	private String protocol;
	/** a counted request has gone out */
	private boolean tried;
	/** the counted request is the one in use */
	private boolean working;
	/** the count was refused: the normal request for the rest of the connection */
	private boolean dropped;
	/** how many computers answered the detection on this connection */
	private int computers;
	/** the request which carries the count and has not been answered yet */
	private String countedRequest;
	/** the counted request answered as it should at least once on this connection */
	private boolean proven;
	/** counted requests in a row which gave no answer while the count was proven */
	private int misses;

	/** a new connection starts from nothing */
	public synchronized void reset()
	{
		can = false;
		protocol = null;
		tried = false;
		working = false;
		dropped = false;
		computers = 0;
		countedRequest = null;
		proven = false;
		misses = 0;
	}

	/**
	 * @param count how many computers answered the detection on this connection
	 */
	public synchronized void onComputers(int count)
	{
		computers = count;
	}

	/**
	 * @param protocol the protocol the adapter reported
	 */
	public synchronized void onProtocol(String reported)
	{
		boolean newCan = isCanProtocol(reported);
		if (protocol == null ? reported != null : !protocol.equals(reported))
		{
			// another protocol is another behaviour of the adapter: try again from
			// nothing, so a car which refused the count is not remembered for ever
			tried = false;
			working = false;
			dropped = false;
		}
		protocol = reported;
		can = newCan;
	}

	/** @return true when the adapter reported a CAN protocol on this connection */
	public synchronized boolean isCan()
	{
		return can;
	}

	/** @return true when the count is in use */
	public synchronized boolean isWorking()
	{
		return working;
	}

	/** @return true when the count was refused for this connection */
	public synchronized boolean isDropped()
	{
		return dropped;
	}

	/**
	 * @param request the request as the protocol built it
	 * @param service the service of the request
	 * @param pid the PID of the request
	 * @return the request with the count on the end when it may be used
	 */
	public synchronized String apply(String request, int service, int pid)
	{
		if (request == null || request.length() == 0 || !can || dropped
			|| computers > 1 || !mayCount(service, pid))
		{
			return request;
		}
		// the count belongs to the command, before the carriage return
		int end = request.length();
		while (end > 0 && (request.charAt(end - 1) == '\r' || request.charAt(end - 1) == '\n'))
		{
			end--;
		}
		String counted = request.substring(0, end) + COUNT + request.substring(end);
		tried = true;
		countedRequest = counted.trim().toUpperCase(Locale.US);
		return counted;
	}

	/**
	 * @param good true when the counted request answered as it should
	 * @param request the request the answer belongs to
	 */
	public synchronized void onAnswer(boolean good, String request)
	{
		if (!tried || countedRequest == null || request == null)
		{
			return;
		}
		if (!countedRequest.equals(request.trim().toUpperCase(Locale.US)))
		{
			// an answer which is not the counted request's own: it says nothing about
			// the count, so it neither keeps it nor throws it away
			return;
		}
		countedRequest = null;
		if (good)
		{
			working = true;
			proven = true;
			misses = 0;
			return;
		}
		working = false;
		dropped = true;
	}

	/** what the protocol has to do after a NO DATA */
	public enum Verdict
	{
		/** nothing to do */
		NOTHING,
		/** send the normal request for the same PID, to judge the count */
		PROBE
	}

	/**
	 * A NO DATA arrived. One NO DATA of a counted request does not drop the count:
	 * on trial the same PID is asked again without the count, and only a normal
	 * request which answers drops it. Once the count has worked, one NO DATA
	 * changes nothing, and it is judged only after three counted requests in a row
	 * without an answer.
	 *
	 * @param request the request the answer belongs to
	 * @return what the protocol has to do now
	 */
	public synchronized Verdict onNoData(String request)
	{
		if (countedRequest == null || request == null
			|| !countedRequest.equals(request.trim().toUpperCase(Locale.US)))
		{
			// not the counted request's own answer: it says nothing about the count
			return Verdict.NOTHING;
		}
		countedRequest = null;
		if (!proven)
		{
			return Verdict.PROBE;
		}
		misses++;
		if (misses < 3)
		{
			return Verdict.NOTHING;
		}
		return Verdict.PROBE;
	}

	/**
	 * @param data true when the normal request for the same PID answered with a value
	 */
	public synchronized void onProbeAnswer(boolean data)
	{
		misses = 0;
		if (data)
		{
			// the same PID answers without the count and not with it: the count
			// really loses answers on this car
			working = false;
			dropped = true;
		}
		// a PID which has no data at all says nothing about the count
	}

	/** a counted request which was replaced, sent again or lost */
	public synchronized void onRequestLost()
	{
		countedRequest = null;
	}

	/**
	 * @param good true when the counted request answered as it should
	 */
	public synchronized void onAnswer(boolean good)
	{
		if (!tried)
		{
			return;
		}
		if (good)
		{
			working = true;
			return;
		}
		// missing, wrong, "?" or NO DATA: the normal request for this connection
		working = false;
		dropped = true;
	}

	/**
	 * @param protocol the protocol the adapter reported
	 * @return true when it is a CAN protocol, where the count may be tried
	 */
	public static boolean isCanProtocol(String protocol)
	{
		if (protocol == null)
		{
			return false;
		}
		String text = protocol.trim().toUpperCase(Locale.US);
		if (text.length() == 0)
		{
			return false;
		}
		if (text.length() == 1)
		{
			// ATDPN itself: 6 to 9 are the four CAN protocols
			char digit = text.charAt(0);
			return digit >= '6' && digit <= '9';
		}
		// the ATDP description of those four protocols
		return text.contains("15765");
	}

	/**
	 * @param service the service of the request
	 * @param pid the PID of the request
	 * @return true when a counted request is safe for it
	 */
	public static boolean mayCount(int service, int pid)
	{
		if (service != ObdProt.OBD_SVC_DATA)
		{
			// codes, freeze frames, vehicle information and the setup are never counted
			return false;
		}
		// the supported PID answers are a bit field, and 0101 is the lamp report
		return pid != 0x00 && pid != 0x20 && pid != 0x40 && pid != 0x01;
	}
}
