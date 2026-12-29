package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.prot.TelegramWriter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * His K3 numbers, measured on a simulated adapter.
 * <p>
 * The adapter is the same on every run and only its waiting changes: a request
 * which says how many answers to expect is answered as soon as the answer is
 * there (25 ms), and a request which does not is answered after the adapter has
 * waited for more answers as well (235 ms more, which is his link at 4.1 answers
 * a second). The rest of the model is the car: one computer or two, 11 bit or
 * 29 bit headers, and an adapter which does not know the count and answers "?".
 * <p>
 * What is measured is what the app stores: readings a second, and rpm readings a
 * second, before the count (no counted request on the wire) and after it.
 */
public class CanRateTest
{
	private static final long START = 1_700_000_000_000L;
	/** the bench moves in five milliseconds, so a 25 ms answer is not rounded away */
	private static final long STEP_MS = 5L;

	/** the adapter has the answer this soon after a counted request */
	private static final long READY_MS = 25L;
	/** and waits this much longer when the request does not say how many */
	private static final long WAIT_MS = 235L;

	private ElmProt prot;
	private Clock clock;
	private Car car;
	/** true when the planner runs as the trip recorder runs it */
	private boolean plannerOn;
	/** true for a car with the throttle pair (the Yaris), false for the others */
	private boolean pairOn = true;
	/** how long the adapter takes for an answer in this run */
	private long readyMs = READY_MS;
	/** and how much longer when the request does not say how many */
	private long waitMs = WAIT_MS;
	private final List<Integer> pids = new ArrayList<Integer>();

	@Before
	public void setUp()
	{
		pairOn = true;
		plannerOn = false;
		readyMs = READY_MS;
		waitMs = WAIT_MS;
		ObdProt.resetAnswerState();
		ObdProt.setPidDataListener(new ObdProt.PidDataListener()
		{
			@Override
			public void onPidData(int service, int pid, long timestampMs)
			{
				pids.add(Integer.valueOf(pid));
			}
		});
	}

	@After
	public void tearDown()
	{
		ObdProt.setPidDataListener(null);
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		PollPlanner.setEnabled(false);
		// leave the planner as the next test expects to find it
		PollPlanner.setPairEnabled(true);
		PollPlanner.reset();
	}

	/** the bench keeps its own time, so ten seconds of the car take milliseconds */
	private static final class Clock implements ObdProt.Clock
	{
		long nowMs;

		Clock(long startMs)
		{
			nowMs = startMs;
		}

		@Override
		public long now()
		{
			return nowMs;
		}
	}

	/** one command which has gone out and not been answered yet */
	private static final class Pending
	{
		final String command;
		final String reply;
		final long atMs;

		Pending(String command, String reply, long atMs)
		{
			this.command = command;
			this.reply = reply;
			this.atMs = atMs;
		}
	}

	/** the simulated car and its adapter */
	private static final class Car implements TelegramWriter
	{
		private final ElmProt prot;
		private final Clock clock;
		private final List<Pending> pending = new ArrayList<Pending>();

		/** every command which went out, oldest first */
		final List<String> sent = new ArrayList<String>();
		/** when each of them went out */
		final List<Long> sentAt = new ArrayList<Long>();

		/** how long the answer takes when the request says how many to expect */
		long readyMs = READY_MS;
		/** and how much longer when it does not */
		long waitMs = WAIT_MS;

		/** 29 bit CAN headers instead of 11 bit */
		boolean bit29;
		/** the K-line: no CAN headers, and the protocol text is not CAN */
		boolean kwp;
		/** the adapter does not know the count and answers "?" to it */
		boolean knowsCount = true;
		/** how many computers answer the detection */
		int computers = 1;
		/** the adapter puts the ECU address in front of the answers when asked to */
		boolean headers = true;
		/** the app asked for headers */
		boolean headersOn;
		/** this adapter does not take the receive filter and answers "?" to it */
		boolean refuseFilter;

		Car(ElmProt prot, Clock clock)
		{
			this.prot = prot;
			this.clock = clock;
			prot.addTelegramWriter(this);
		}

		/** @return true when this request carries the expected number of answers */
		boolean counted(String command)
		{
			return command.length() == 5 && command.startsWith("01");
		}

		private String protocol()
		{
			if (kwp)
			{
				return "AUTO, ISO 14230-4 (KWP 5BAUD)";
			}
			return bit29 ? "AUTO, ISO 15765-4 (CAN 29/500)"
				: "AUTO, ISO 15765-4 (CAN 11/500)";
		}

		@Override
		public int writeTelegram(char[] buffer)
		{
			return writeTelegram(buffer, 0, null);
		}

		@Override
		public int writeTelegram(char[] buffer, int type, Object id)
		{
			String command = new String(buffer).trim().toUpperCase(Locale.US);
			long now = clock.now();
			if ("ATH1".equals(command))
			{
				headersOn = true;
			}
			else if ("ATH0".equals(command))
			{
				headersOn = false;
			}
			sent.add(command);
			sentAt.add(Long.valueOf(now));
			if (counted(command) && !knowsCount)
			{
				// this adapter has never heard of the count: "?" at once
				pending.add(new Pending(command, "?", now + 3L));
				return buffer.length;
			}
			long delay;
			if (command.startsWith("AT"))
			{
				delay = 2L;
			}
			else if ("0100".equals(command) || "0120".equals(command))
			{
				delay = 10L;
			}
			else if (counted(command))
			{
				delay = readyMs;
			}
			else
			{
				delay = readyMs + waitMs;
			}
			pending.add(new Pending(command, replyTo(command), now + delay));
			return buffer.length;
		}

		private String replyTo(String command)
		{
			if ("ATZ".equals(command) || "ATI".equals(command))
			{
				return "ELM327 v1.5";
			}
			if ("ATDP".equals(command))
			{
				return protocol();
			}
			if ("ATDPN".equals(command))
			{
				return "6";
			}
			if (refuseFilter && command.startsWith("ATCRA") && command.length() > 5)
			{
				// an adapter which does not take the filter: the app must give it up
				return "?";
			}
			if (command.startsWith("AT"))
			{
				return "OK";
			}
			if ("0100".equals(command))
			{
				return withHeader("4100BE3FA813");
			}
			if ("0120".equals(command))
			{
				return withHeader("412080000000");
			}
			if (command.startsWith("01") && command.length() >= 4)
			{
				return withHeader("41" + command.substring(2, 4) + "5000");
			}
			return "OK";
		}

		private String withHeader(String payload)
		{
			if (kwp || !headers || !headersOn)
			{
				return payload;
			}
			return "7E8" + String.format(Locale.US, "%02X", Integer.valueOf(payload.length() / 2))
				+ payload;
		}

		/** deliver everything which is due, the answer and then its prompt */
		void deliverDue()
		{
			long now = clock.now();
			List<Pending> due = new ArrayList<Pending>();
			for (Pending one : pending)
			{
				if (one.atMs <= now)
				{
					due.add(one);
				}
			}
			for (Pending one : due)
			{
				pending.remove(one);
				prot.handleTelegram(one.reply.toCharArray());
				deliverSecondComputer(one.command);
				prot.handleTelegram(">".toCharArray());
			}
		}

		/** the second computer answers the detection as well */
		private void deliverSecondComputer(String command)
		{
			if (computers < 2 || kwp || !headers || !headersOn)
			{
				return;
			}
			if ("0100".equals(command) || "0120".equals(command))
			{
				prot.handleTelegram(("0120".equals(command)
					? "7E906412000000000" : "7E906410080000000").toCharArray());
			}
		}
	}

	/** the clock moves, the protocol is ticked, the answers which are due arrive */
	private void run(long ms)
	{
		for (long passed = 0L; passed < ms; passed += STEP_MS)
		{
			clock.nowMs += STEP_MS;
			prot.tick(clock.now());
			car.deliverDue();
		}
	}

	/**
	 * @param learnProtocol true when the app asks the adapter for its protocol, as
	 *                      it does once the setup has finished
	 * @param bit29         true for 29 bit headers
	 * @param computers     how many computers answer the detection
	 * @param knowsCount    false for an adapter which does not know the count
	 */
	/** the adapter of this test does not take the receive filter */
	private boolean refuseFilter;

	private void connect(boolean learnProtocol, boolean bit29, int computers, boolean knowsCount,
		boolean kwp)
	{
		ObdProt.resetAnswerState();
		clock = new Clock(START);
		ObdProt.setClock(clock);
		prot = new ElmProt();
		car = new Car(prot, clock);
		car.bit29 = bit29;
		car.computers = computers;
		car.readyMs = readyMs;
		car.waitMs = waitMs;
		car.knowsCount = knowsCount;
		car.kwp = kwp;
		car.headers = !kwp;
		car.refuseFilter = refuseFilter;
		pids.clear();
		prot.reset();
		run(20000L);
		if (learnProtocol)
		{
			prot.sendCommand(ElmProt.CMD.GETPROT, 0);
			run(500L);
		}
		if (plannerOn)
		{
			// the trip recorder does this when a trip starts: the planner on, the
			// throttle pair on for the Yaris, and the normal group periods
			PollPlanner.setEnabled(true);
			PollPlanner.setPairEnabled(pairOn);
			PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
			PollPlanner.reset();
		}
		prot.setService(ObdProt.OBD_SVC_DATA);
		run(2000L);
	}

	/** @return readings a second and rpm readings a second over the window */
	private double[] measure(long windowMs)
	{
		int from = pids.size();
		int rpmFrom = countRpm(from, pids.size());
		long started = clock.now();
		run(windowMs);
		long ended = clock.now();
		double seconds = (ended - started) / 1000.0;
		int answers = pids.size() - from;
		int rpm = countRpm(from, pids.size()) - rpmFrom;
		return new double[]{answers / seconds, rpm / seconds};
	}

	private int countRpm(int from, int to)
	{
		int found = 0;
		for (int i = from; i < to; i++)
		{
			if (pids.get(i).intValue() == 0x0C)
			{
				found++;
			}
		}
		return found;
	}

	private static String fmt(double[] rate)
	{
		return String.format(Locale.US, "%.1f answers/s, %.1f rpm/s", Double.valueOf(rate[0]),
			Double.valueOf(rate[1]));
	}

	/** @return how many counted requests went out on this connection */
	private int countedRequests()
	{
		int found = 0;
		for (String command : car.sent)
		{
			if (car.counted(command))
			{
				found++;
			}
		}
		return found;
	}

	/**
	 * @param pid a PID
	 * @return true when it is one of the fast readings on the Yaris, where the
	 *         throttle pair is on: rpm, speed, air flow and both throttle sensors
	 */
	private static boolean isFastPid(int pid)
	{
		return pid == 0x0C || pid == 0x0D || pid == 0x10 || pid == 0x11 || pid == 0x47;
	}

	/**
	 * @param label  what this window is
	 * @param from   first reading index of the window
	 * @param to     last reading index of the window
	 * @param windowMs how long the window is
	 */
	private void report(String label, int from, int to, long windowMs)
	{
		java.util.Map<Integer, Integer> tally = new java.util.TreeMap<Integer, Integer>();
		int rpm = 0;
		int fast = 0;
		for (int i = from; i < to; i++)
		{
			int pid = pids.get(i).intValue();
			Integer seen = tally.get(Integer.valueOf(pid));
			tally.put(Integer.valueOf(pid), Integer.valueOf(seen == null ? 1 : seen.intValue() + 1));
			if (pid == 0x0C)
			{
				rpm++;
			}
			if (isFastPid(pid))
			{
				fast++;
			}
		}
		double seconds = windowMs / 1000.0;
		StringBuilder perPid = new StringBuilder();
		for (java.util.Map.Entry<Integer, Integer> one : tally.entrySet())
		{
			perPid.append(String.format(Locale.US, "%02X:%d ",
				one.getKey(), one.getValue()));
		}
		System.out.println(String.format(Locale.US,
			"K3RATE %s: %d readings in %.0f s (%.1f/s), rpm %d (%.1f/s), fast %d (%.0f%%); per PID %s",
			label, Integer.valueOf(to - from), Double.valueOf(seconds),
			Double.valueOf((to - from) / seconds), Integer.valueOf(rpm),
			Double.valueOf(rpm / seconds), Integer.valueOf(fast),
			Double.valueOf(100.0 * fast / Math.max(1, to - from)), perPid.toString().trim()));
	}

	/** the two windows he asked for, on the connection which is open now */
	private void twoWindows(String what)
	{
		int firstFrom = pids.size();
		run(10000L);
		report(what + ", first 10 s", firstFrom, pids.size(), 10000L);
		// from 30 s after live data started, for 30 s
		run(20000L);
		int laterFrom = pids.size();
		run(30000L);
		report(what + ", 30 to 60 s", laterFrom, pids.size(), 30000L);
	}

	@Test
	public void rpmShareWithThePlannerOn()
	{
		// one computer, the count in use: an answer every 25 ms
		plannerOn = true;
		readyMs = 25L;
		waitMs = 235L;
		connect(true, false, 1, true, false);
		twoWindows("one computer, 25 ms");
		// two computers: the count is not used, an answer every 250 ms, and the car
		// has no throttle pair (the Honda)
		plannerOn = true;
		pairOn = false;
		readyMs = 250L;
		waitMs = 0L;
		connect(false, false, 2, true, false);
		twoWindows("two computers, 250 ms");
	}

	@Test
	public void elevenBitOneComputer()
	{
		connect(false, false, 1, true, false);
		assertEquals("no count before", 0, countedRequests());
		double[] before = measure(10000L);
		connect(true, false, 1, true, false);
		assertTrue("the count went out", countedRequests() > 0);
		double[] after = measure(10000L);
		System.out.println("K3RATE 11 bit 1 computer: before " + fmt(before)
			+ ", after " + fmt(after));
		assertTrue("the count makes live data faster, before " + fmt(before) + " after "
			+ fmt(after), after[0] > before[0] * 3.0);
		assertTrue("the rpm comes faster, before " + fmt(before) + " after " + fmt(after),
			after[1] > before[1] * 3.0);
	}

	@Test
	public void twentyNineBitOneComputer()
	{
		connect(false, true, 1, true, false);
		assertEquals("no count before", 0, countedRequests());
		double[] before = measure(10000L);
		connect(true, true, 1, true, false);
		assertTrue("the count went out", countedRequests() > 0);
		double[] after = measure(10000L);
		System.out.println("K3RATE 29 bit 1 computer: before " + fmt(before)
			+ ", after " + fmt(after));
		assertTrue("the count makes live data faster, before " + fmt(before) + " after "
			+ fmt(after), after[0] > before[0] * 3.0);
	}

	@Test
	public void twoComputersKeepTheRateTheyHad()
	{
		// his Honda rule, kept for the case he named: the adapter refuses the filter,
		// so both computers are heard and the request stays uncounted
		// his Honda rule for the case he named: the adapter refuses the filter, so
		// both computers are heard and the request stays uncounted
		refuseFilter = true;
		connect(false, false, 2, true, false);
		double[] before = measure(10000L);
		connect(true, false, 2, true, false);
		assertEquals("no count with two computers", 0, countedRequests());
		double[] after = measure(10000L);
		System.out.println("K3RATE 11 bit 2 computers: before " + fmt(before)
			+ ", after " + fmt(after));
		assertTrue("two computers keep the normal request, before " + fmt(before) + " after "
			+ fmt(after), after[0] < before[0] * 1.2 && after[0] > before[0] * 0.8);
	}

	@Test
	public void anAdapterWhichDoesNotKnowTheCountGoesBackAtOnce()
	{
		connect(true, false, 1, false, false);
		int at = -1;
		for (int i = 0; i < car.sent.size(); i++)
		{
			if (car.counted(car.sent.get(i)))
			{
				at = i;
				break;
			}
		}
		assertTrue("a counted request went out", at >= 0);
		String next = null;
		long tookMs = -1L;
		for (int i = at + 1; i < car.sent.size(); i++)
		{
			String command = car.sent.get(i);
			if (command.length() == 4 && command.startsWith("01"))
			{
				next = command;
				tookMs = car.sentAt.get(i).longValue() - car.sentAt.get(at).longValue();
				break;
			}
		}
		assertNotNull("the normal request came back", next);
		System.out.println("K3RATE adapter without the count: " + car.sent.get(at)
			+ " answered \"?\", then " + next + " after " + tookMs + " ms, counted requests on the"
			+ " whole connection: " + countedRequests());
		assertEquals("the count is not tried again on this connection", 1, countedRequests());
		assertTrue("the normal request came back within a second, took " + tookMs + " ms",
			tookMs >= 0L && tookMs < 1000L);
	}

	/**
	 * Every command b12 sent on the K-line, captured from be3edeb5 with this same
	 * bench: the setup, the detection with headers on and off, the protocol
	 * question, and the first live requests.
	 */
	private static final String[] B12_KLINE = {
		"ATZ", "ATE0", "ATL0", "ATS0", "ATAT0", "ATSP0", "ATH1", "0100", "0120",
		"ATH0", "ATDP", "0100", "0120", "0101", "0103", "0104", "0105", "0106",
		"0107", "010B", "010C"
	};

	@Test
	public void klineCommandsAreUnchanged()
	{
		connect(true, false, 1, true, true);
		List<String> sent = car.sent;
		System.out.println("K3RATE K-line commands: " + sent);
		assertEquals("the K-line sends as many commands as b12", B12_KLINE.length, sent.size());
		for (int i = 0; i < B12_KLINE.length; i++)
		{
			assertEquals("command " + (i + 1) + " of the K-line is b12's", B12_KLINE[i],
				sent.get(i));
		}
		for (String command : sent)
		{
			assertFalse("no count on the K-line: " + sent, car.counted(command));
		}
		assertFalse("and the vehicle info parse leaves the K-line payload alone",
			ObdProt.isCanProtocol());
	}
}
