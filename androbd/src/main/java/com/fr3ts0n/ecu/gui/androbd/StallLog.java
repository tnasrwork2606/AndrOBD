/*
 * Yaris Monitor - one line for every stall and every recovery
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The stall log: what the link did when it stopped answering, kept in the
 * existing app_event table so it survives a restart and needs no new schema.
 * <p>
 * One line for each thing that happened, with what he asked for: the time, the
 * last command which went out, the last answer which came back, whether the
 * setup had finished, the attempt number, and how it recovered.
 */
final class StallLog
{
	/** the link stopped answering */
	static final String KIND_STALL = "stall";
	/** live data came back */
	static final String KIND_RECOVERED = "recovered";
	/** the car did not answer the search and it is asked again */
	static final String KIND_SEARCH_FAILED = "search_failed";
	/** the adapter was set up again by the app */
	static final String KIND_ADAPTER_RESET = "adapter_reset";
	/** the adapter restarted by itself */
	static final String KIND_ADAPTER_RESTART = "adapter_restart";

	/** his point 1 after b14: the car refused a live request for one PID */
	static final String KIND_REFUSED = "refused_pid";

	/** his point 1 after b14: the car stopped answering before the engine started */
	static final String KIND_CAR_NOT_READY = "car_not_ready";
	/** and it answers again, so the trip may start */
	static final String KIND_CAR_READY = "car_ready";

	/** the kinds this log keeps, so the marks and the fault history stay apart */
	static final String[] KINDS = {KIND_STALL, KIND_RECOVERED, KIND_SEARCH_FAILED,
		KIND_ADAPTER_RESET, KIND_ADAPTER_RESTART, KIND_REFUSED, KIND_CAR_NOT_READY,
		KIND_CAR_READY};

	/** one line of the log */
	static final class Event
	{
		final long tsMs;
		final String kind;
		final String detail;

		Event(long tsMs, String kind, String detail)
		{
			this.tsMs = tsMs;
			this.kind = kind;
			this.detail = detail == null ? "" : detail;
		}
	}

	private StallLog()
	{
		// static use only
	}

	/**
	 * @param kind what happened
	 * @param lastCommand the last command which went out, may be empty
	 * @param lastAnswer the last answer which came back, may be empty
	 * @param setupDone true when the setup had finished
	 * @param attempt which attempt this is, 0 when it does not apply
	 * @param how how it ended, may be empty
	 * @return the detail text of one line
	 */
	static String detail(String kind, String lastCommand, String lastAnswer,
	                     boolean setupDone, int attempt, String how)
	{
		return detail(kind, null, lastCommand, lastAnswer, setupDone, attempt, how);
	}

	/**
	 * @param kind what happened
	 * @param car the car the link was on, written on the line; null keeps the line
	 *            exactly as it was before there were several cars
	 * @param lastCommand the last command which went out, may be empty
	 * @param lastAnswer the last answer which came back, may be empty
	 * @param setupDone true when the setup had finished
	 * @param attempt which attempt this is, 0 when it does not apply
	 * @param how how it ended, may be empty
	 * @return the detail text of one line
	 */
	static String detail(String kind, String car, String lastCommand, String lastAnswer,
	                     boolean setupDone, int attempt, String how)
	{
		StringBuilder text = new StringBuilder();
		text.append(kind);
		if (car != null && car.length() > 0)
		{
			text.append("; car ").append(car);
		}
		text.append("; command ").append(emptyToDash(lastCommand));
		text.append("; answer ").append(emptyToDash(withoutVehicleId(lastCommand, lastAnswer)));
		text.append("; setup ").append(setupDone ? "finished" : "not finished");
		if (attempt > 0)
		{
			text.append("; attempt ").append(attempt);
		}
		if (how != null && how.length() > 0)
		{
			text.append("; ").append(how);
		}
		return text.toString();
	}

	/**
	 * An answer to service 09 can hold the VIN, which identifies the car. It must
	 * never be written to a log, in this app or anywhere else it could be copied.
	 *
	 * @param lastCommand the command which was on the line
	 * @param lastAnswer its answer
	 * @return the answer, or a dash when it answers service 09
	 */
	static String withoutVehicleId(String lastCommand, String lastAnswer)
	{
		if (lastAnswer != null)
		{
			// the command on the line may already be the next one: the answer itself
			// says which service it belongs to, and a 49 answer is a 09 answer
			String answer = lastAnswer.trim().toUpperCase(Locale.US);
			if (answer.startsWith("49") || answer.startsWith("014") && answer.contains("49"))
			{
				return "-";
			}
		}
		if (lastCommand != null)
		{
			String command = lastCommand.trim().toUpperCase(Locale.US);
			if (command.startsWith("09") || command.startsWith("AT")
				&& command.contains("09"))
			{
				return "-";
			}
		}
		return lastAnswer;
	}

	private static String emptyToDash(String value)
	{
		if (value == null)
		{
			return "-";
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? "-" : trimmed;
	}

	/**
	 * What a car which is switched off must not do: a line every four seconds for
	 * as long as it stays off. The first failed search is written, the rest are
	 * counted, and the count is written once when the car answers again.
	 */
	static final class SearchFailures
	{
		/** how many failed searches the caller has already seen */
		private int seen;

		/** failed searches since the first line was written */
		private int count;

		/** true while the first line of this silence has been written */
		private boolean logged;

		/** how many failures the line which was just written names */
		private int lastReported;

		/**
		 * @param retries how often the search was asked again, from the protocol
		 * @param adapterReady the setup finished, so the car answered at last
		 * @return 0 for no line, 1 for the first failed search, 2 for the count line
		 */
		int update(int retries, boolean adapterReady)
		{
			if (retries > seen)
			{
				seen = retries;
				count++;
				if (!logged)
				{
					logged = true;
					lastReported = count;
					return 1;
				}
				return 0;
			}
			if (logged && adapterReady)
			{
				logged = false;
				lastReported = count;
				count = 0;
				seen = retries;
				return 2;
			}
			return 0;
		}

		/** @return how many failed searches the line which was just written names */
		int count()
		{
			return lastReported;
		}
	}

	/**
	 * @param events the lines, newest first
	 * @return the text shown on the screen and copied by the button, oldest first
	 */
	/**
	 * The measured request rate, shown above the events: what the adapter really
	 * delivered, not what the app asked for.
	 *
	 * @param rate answers a second
	 * @return the line as the stall log shows it
	 */
	static String rateLine(double rate)
	{
		return String.format(Locale.US, "%.1f answers a second", Double.valueOf(rate));
	}

	/**
	 * The last rate that was measured before this connection, as the stall log
	 * shows it when nothing is running: "Last: 38.1 answers a second, BMW, 29 Dec
	 * 18:42". A store which never measured one shows no line at all.
	 *
	 * @param saved rate, car and moment, as RateMemo.read returns them
	 * @return the line, or an empty string when there is nothing to show
	 */
	static String lastLine(String[] saved)
	{
		if (saved == null || saved.length != 3)
		{
			return "";
		}
		long atMs;
		try
		{
			atMs = Long.parseLong(saved[2]);
		}
		catch (NumberFormatException notANumber)
		{
			return "";
		}
		String car = saved[1] == null ? "" : saved[1].trim();
		String when = new SimpleDateFormat("d MMM HH:mm", Locale.US).format(new Date(atMs));
		return "Last: " + saved[0] + " answers a second"
			+ (car.length() == 0 ? "" : ", " + car) + ", " + when;
	}

	static String text(List<Event> events)
	{
		if (events == null || events.isEmpty())
		{
			return "";
		}
		List<Event> ordered = new ArrayList<Event>(events);
		Collections.sort(ordered, new java.util.Comparator<Event>()
		{
			@Override
			public int compare(Event a, Event b)
			{
				return Long.compare(a.tsMs, b.tsMs);
			}
		});
		SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
		StringBuilder text = new StringBuilder();
		for (Event event : ordered)
		{
			text.append(format.format(new Date(event.tsMs))).append(' ')
				.append(event.detail).append('\n');
		}
		return text.toString();
	}

	/**
	 * @param events the lines the store returned, newest first
	 * @param limit how many lines to keep
	 * @return the newest lines, newest first, at most limit of them
	 */
	static List<Event> newest(List<Event> events, int limit)
	{
		List<Event> kept = new ArrayList<Event>();
		if (events == null)
		{
			return kept;
		}
		List<Event> ordered = new ArrayList<Event>(events);
		Collections.sort(ordered, new java.util.Comparator<Event>()
		{
			@Override
			public int compare(Event a, Event b)
			{
				return Long.compare(b.tsMs, a.tsMs);
			}
		});
		for (Event event : ordered)
		{
			if (kept.size() >= limit)
			{
				break;
			}
			kept.add(event);
		}
		return kept;
	}
}
