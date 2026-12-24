package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.prot.TelegramWriter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * An ELM327 on its own thread for the setup tests: it answers each command after
 * the transport delay named, it can lose the answer and the prompt of a command
 * named, and it reports anything the protocol threw while handling an answer.
 * <p>
 * The answers are delivered from the adapter's own thread, the way the real
 * reader delivers them, never from inside the write.
 */
final class SetupLink implements TelegramWriter
{
	private static final String SUPPORTED_0100 = "4100BE3FA813";
	private static final String SUPPORTED_0120 = "412080000000";

	private final ElmProt prot;
	private final long delayMs;
	private final Deque<String> outstanding = new ArrayDeque<String>();
	private final List<String> sentLog = new ArrayList<String>();
	private final Thread thread;

	private volatile boolean running = true;
	private volatile int answers;
	private volatile int liveAnswers;
	private volatile int lostAnswers;
	private volatile String pendingAnswer;
	private volatile long answerDueMs;
	private volatile Throwable failure;
	private volatile String protocolName = "AUTO, ISO 15765-4 (CAN 11/500)";
	/** commands whose next answer and prompt are lost */
	private final List<String> loseOnce = new ArrayList<String>();

	SetupLink(ElmProt prot, long delayMs)
	{
		this.prot = prot;
		this.delayMs = delayMs;
		prot.addTelegramWriter(this);
		thread = new Thread(new Runnable()
		{
			@Override
			public void run()
			{
				loop();
			}
		}, "setup-elm327");
		thread.setDaemon(true);
	}

	void start()
	{
		thread.start();
	}

	void stop()
	{
		running = false;
		thread.interrupt();
		try
		{
			thread.join(1000L);
		}
		catch (InterruptedException ex)
		{
			Thread.currentThread().interrupt();
		}
	}

	/** @param name the protocol the adapter reports for ATDP */
	void setProtocolName(String name)
	{
		protocolName = name;
	}

	/** lose the answer and the prompt of the next request of that command */
	void loseAnswerOf(String command)
	{
		synchronized (loseOnce)
		{
			loseOnce.add(command.toUpperCase(Locale.US));
		}
	}

	int answers()
	{
		return answers;
	}

	int liveAnswers()
	{
		return liveAnswers;
	}

	int lostAnswers()
	{
		return lostAnswers;
	}

	boolean hasSent(String command)
	{
		synchronized (outstanding)
		{
			return sentLog.contains(command.toUpperCase(Locale.US));
		}
	}

	int sentCount(String command)
	{
		int count = 0;
		synchronized (outstanding)
		{
			for (String sent : sentLog)
			{
				if (sent.equals(command.toUpperCase(Locale.US)))
				{
					count++;
				}
			}
		}
		return count;
	}

	void rethrowFailure()
	{
		Throwable thrown = failure;
		if (thrown != null)
		{
			throw new AssertionError("the protocol threw while handling an answer: " + thrown);
		}
	}

	private void loop()
	{
		while (running)
		{
			try
			{
				long now = System.currentTimeMillis();
				if (answerDueMs > 0L && now >= answerDueMs)
				{
					String reply = pendingAnswer;
					answerDueMs = 0L;
					pendingAnswer = null;
					if (reply != null)
					{
						deliver(reply);
					}
				}
				String command = null;
				synchronized (outstanding)
				{
					if (answerDueMs == 0L && !outstanding.isEmpty())
					{
						command = outstanding.pollFirst();
					}
				}
				if (command != null)
				{
					boolean lose = false;
					synchronized (loseOnce)
					{
						lose = loseOnce.remove(command);
					}
					if (lose)
					{
						// the answer and its prompt are both gone: nothing arrives
						// which could move the protocol on
						lostAnswers++;
						continue;
					}
					pendingAnswer = replyTo(command);
					answerDueMs = now + delayMs;
				}
				Thread.sleep(2L);
			}
			catch (InterruptedException ex)
			{
				return;
			}
		}
	}

	private void deliver(String reply)
	{
		answers++;
		if (reply.startsWith("41"))
		{
			liveAnswers++;
		}
		try
		{
			prot.handleTelegram(reply.toCharArray());
			prot.handleTelegram(">".toCharArray());
		}
		catch (Throwable thrown)
		{
			if (failure == null)
			{
				failure = thrown;
			}
		}
	}

	private String replyTo(String command)
	{
		String upper = command.toUpperCase(Locale.US);
		if ("ATZ".equals(upper) || "ATI".equals(upper))
		{
			return "ELM327 v1.5";
		}
		if ("ATDP".equals(upper))
		{
			return protocolName;
		}
		if (upper.startsWith("AT"))
		{
			return "OK";
		}
		if ("0100".equals(upper))
		{
			return SUPPORTED_0100;
		}
		if ("0120".equals(upper))
		{
			return SUPPORTED_0120;
		}
		if (upper.startsWith("01") && upper.length() >= 4)
		{
			return "41" + upper.substring(2, 4) + "5000";
		}
		return "NO DATA";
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
		synchronized (outstanding)
		{
			outstanding.addLast(command);
			sentLog.add(sentLog.size(), command);
		}
		return buffer.length;
	}
}
