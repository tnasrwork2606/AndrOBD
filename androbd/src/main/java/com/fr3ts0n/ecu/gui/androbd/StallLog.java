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

	/** the kinds this log keeps, so the marks and the fault history stay apart */
	static final String[] KINDS = {KIND_STALL, KIND_RECOVERED, KIND_SEARCH_FAILED,
		KIND_ADAPTER_RESET, KIND_ADAPTER_RESTART};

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
		StringBuilder text = new StringBuilder();
		text.append(kind);
		text.append("; command ").append(emptyToDash(lastCommand));
		text.append("; answer ").append(emptyToDash(lastAnswer));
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
	 * @param events the lines, newest first
	 * @return the text shown on the screen and copied by the button, oldest first
	 */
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
