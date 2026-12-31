/*
 * Yaris Monitor - the car questions which are still open
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import java.util.ArrayList;
import java.util.List;

/**
 * The trips whose car he has not said yet.
 * <p>
 * The question used to live in memory only, so a disconnect or an app restart
 * lost it and the trip stayed on the wrong car for ever. It is kept in the
 * database now, one entry per trip: which trip, when it started, and the
 * fingerprint of the car which asked. Plain Java, so the text it is kept in can
 * be tested without a phone.
 */
final class CarQuestion
{
	/** one open question */
	static final class Entry
	{
		/** the trip whose car is not known */
		final long tripId;
		/** when that trip started, so the question can say which trip it is */
		final long startedMs;
		/** the fingerprint of the car which asked */
		final String fingerprint;

		Entry(long tripId, long startedMs, String fingerprint)
		{
			this.tripId = tripId;
			this.startedMs = startedMs;
			this.fingerprint = fingerprint == null ? "" : fingerprint;
		}
	}

	/** between two entries */
	private static final String ROWS = "\n";
	/** between the three parts of one entry; a fingerprint has none of these */
	private static final String PARTS = "\t";

	private final List<Entry> entries = new ArrayList<Entry>();

	/**
	 * @param text what was kept in the database, may be null or empty
	 * @return the questions it holds, never null
	 */
	static CarQuestion parse(String text)
	{
		CarQuestion question = new CarQuestion();
		if (text == null || text.trim().length() == 0)
		{
			return question;
		}
		String[] rows = text.split(ROWS);
		for (String row : rows)
		{
			/* his point 2 after b14: a question asked for a car which could not be
			   recognised has an empty fingerprint, and split() drops the empty last
			   part, so the saved row had two parts and was thrown away. */
			String[] parts = row.split(PARTS, -1);
			if (parts.length < 3)
			{
				// a line which cannot be read is dropped, not guessed at
				continue;
			}
			try
			{
				long tripId = Long.parseLong(parts[0].trim());
				long startedMs = Long.parseLong(parts[1].trim());
				StringBuilder fingerprint = new StringBuilder(parts[2]);
				// a fingerprint can hold the separator of the fields, never the rows
				for (int i = 3; i < parts.length; i++)
				{
					fingerprint.append(PARTS).append(parts[i]);
				}
				if (tripId > 0L)
				{
					question.add(tripId, startedMs, fingerprint.toString());
				}
			}
			catch (NumberFormatException notANumber)
			{
				// the same: an unreadable line is dropped
			}
		}
		return question;
	}

	/**
	 * @param tripId the trip
	 * @param startedMs when it started
	 * @param fingerprint the car which asked
	 */
	void add(long tripId, long startedMs, String fingerprint)
	{
		remove(tripId);
		entries.add(new Entry(tripId, startedMs, fingerprint));
	}

	/**
	 * @param tripId the trip which was answered
	 * @return true when that trip had a question
	 */
	boolean remove(long tripId)
	{
		for (int i = 0; i < entries.size(); i++)
		{
			if (entries.get(i).tripId == tripId)
			{
				entries.remove(i);
				return true;
			}
		}
		return false;
	}

	/** @return the newest question, or null when there is none */
	Entry first()
	{
		if (entries.isEmpty())
		{
			return null;
		}
		return entries.get(entries.size() - 1);
	}

	/**
	 * @param tripId a trip
	 * @return its question, or null when it has none
	 */
	Entry of(long tripId)
	{
		for (Entry entry : entries)
		{
			if (entry.tripId == tripId)
			{
				return entry;
			}
		}
		return null;
	}

	boolean isEmpty()
	{
		return entries.isEmpty();
	}

	int size()
	{
		return entries.size();
	}

	/** @return the text kept in the database */
	String format()
	{
		StringBuilder out = new StringBuilder();
		for (Entry entry : entries)
		{
			if (out.length() > 0)
			{
				out.append(ROWS);
			}
			out.append(entry.tripId).append(PARTS).append(entry.startedMs)
				.append(PARTS).append(entry.fingerprint);
		}
		return out.toString();
	}
}
