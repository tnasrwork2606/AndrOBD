package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.prot.TelegramWriter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A small adapter for the tests: it records the commands the protocol sends and
 * answers them when the test pumps it.
 * <p>
 * Answering from inside the send would recurse, because every answer makes the
 * protocol send the next command, so the answer is only delivered when the test
 * asks for it.
 */
final class FakeAdapter implements TelegramWriter
{
	/** what an unknown command is answered with */
	static final String NO_DATA = "NO DATA";

	private final ElmProt prot;
	private final List<String> sent = new ArrayList<String>();
	private final Map<String, String> answers = new HashMap<String, String>();

	FakeAdapter(ElmProt prot)
	{
		this.prot = prot;
		prot.addTelegramWriter(this);
		// the adapter itself, as the protocol expects it
		answers.put("ATZ", "ELM327 v1.5");
		answers.put("ATE0", "OK");
		answers.put("ATL0", "OK");
		answers.put("ATS0", "OK");
		answers.put("ATH0", "OK");
		answers.put("ATH1", "OK");
		answers.put("ATSP0", "OK");
		answers.put("ATAT0", "OK");
		answers.put("ATAT1", "OK");
		answers.put("ATAT2", "OK");
		// PIDs supported: 01, 03, 04, 05, 06, 07, 0C, 0D, 0F, 10, 11, 14, 15, 1C, 20
		answers.put("0100", "4100BE3FA813");
		// the first block of the next group, so the supported list ends there
		answers.put("0120", "412080000000");
	}

	/** @return the number of commands waiting for an answer */
	int pending()
	{
		return sent.size();
	}

	/** @return the commands waiting for an answer, oldest first */
	List<String> pendingCommands()
	{
		return new ArrayList<String>(sent);
	}

	/** forget what was sent, for a new connection */
	void clear()
	{
		sent.clear();
	}

	/**
	 * @param command the command text, without the trailing prompt
	 * @param reply the answer the adapter sends, without the prompt
	 */
	void answer(String command, String reply)
	{
		answers.put(command.toUpperCase(), reply);
	}

	/** @return true when one of the waiting commands is that command */
	boolean hasPending(String command)
	{
		return sent.contains(command.toUpperCase());
	}

	/**
	 * answer the oldest waiting command, which may queue the next one
	 *
	 * @return the command that was answered, or null when nothing was waiting
	 */
	String pump()
	{
		if (sent.isEmpty())
		{
			return null;
		}
		String command = sent.remove(0);
		String reply = answers.get(command);
		if (reply == null)
		{
			reply = NO_DATA;
		}
		prot.handleTelegram(reply.toCharArray());
		prot.handleTelegram(">".toCharArray());
		return command;
	}

	/**
	 * answer up to that many waiting commands
	 *
	 * @param limit how many answers to give at most
	 * @return the commands which were answered
	 */
	List<String> pump(int limit)
	{
		List<String> answered = new ArrayList<String>();
		for (int i = 0; i < limit; i++)
		{
			String command = pump();
			if (command == null)
			{
				break;
			}
			answered.add(command);
		}
		return answered;
	}

	@Override
	public int writeTelegram(char[] buffer)
	{
		return writeTelegram(buffer, 0, null);
	}

	@Override
	public int writeTelegram(char[] buffer, int type, Object id)
	{
		sent.add(new String(buffer).trim().toUpperCase());
		return buffer.length;
	}
}
