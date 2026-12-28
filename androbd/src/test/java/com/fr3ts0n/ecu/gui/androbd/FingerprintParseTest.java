package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.ecu.prot.obd.SupportedPids;
import com.fr3ts0n.prot.TelegramWriter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The fingerprint through the real parser: the whole adapter setup runs in order,
 * every command is answered as the adapter answers it, and the engine computer's
 * answer is the one the fingerprint uses whatever order the computers answer in.
 * <p>
 * On the build before the fix the "engine first" runs saved the transmission's
 * data, because every answer was filed under the last address the parser saw.
 */
public class FingerprintParseTest
{
	private static final String ENGINE_11 = "7E8";
	private static final String TRANSMISSION_11 = "7E9";
	private static final String ENGINE_29 = "18DAF110";
	private static final String TRANSMISSION_29 = "18DAF11D";

	/** the answers of the two computers, engine first */
	private static final String[][] CAN_11_ENGINE_FIRST = {
		{"7E8064100BE3EA813", "7E906410088180011"},
		{"7E80641209005B015", "7E906412080018001"},
		{"7E80641407ADC0001", "7E906414040800000"}};
	/** the same answers, transmission first */
	private static final String[][] CAN_11_TRANSMISSION_FIRST = {
		{"7E906410088180011", "7E8064100BE3EA813"},
		{"7E906412080018001", "7E80641209005B015"},
		{"7E906414040800000", "7E80641407ADC0001"}};
	private static final String[][] CAN_29_ENGINE_FIRST = {
		{"18DAF110064100BE3EA813", "18DAF11D06410088180011"},
		{"18DAF1100641209005B015", "18DAF11D06412080018001"},
		{"18DAF1100641407ADC0001", "18DAF11D06414040800000"}};
	private static final String[][] CAN_29_TRANSMISSION_FIRST = {
		{"18DAF11D06410088180011", "18DAF110064100BE3EA813"},
		{"18DAF11D06412080018001", "18DAF1100641209005B015"},
		{"18DAF11D06414040800000", "18DAF1100641407ADC0001"}};

	/** one computer on K-line, no headers */
	private static final String[][] KLINE = {
		{"4100BE3EA813"}, {"41209005B015"}, {"41407ADC0001"}};

	private final List<String> queue = new ArrayList<String>();
	private final List<String> toTheCar = new ArrayList<String>();
	private boolean headersOn = true;
	private String protocolAnswer = "AUTO,ISO15765-4(CAN11/500)";

	@Before
	public void setUp()
	{
		PollPlanner.setEnabled(false);
		PollPlanner.reset();
		ObdProt.resetLinkState();
		ObdProt.resetFixedPid();
		SupportedPids.reset();
	}

	@After
	public void tearDown()
	{
		ObdProt.resetLinkState();
		SupportedPids.reset();
	}

	/** runs the whole setup against a scripted adapter and returns the protocol */
	private ElmProt run(String protocol, String[][] detection)
	{
		queue.clear();
		toTheCar.clear();
		headersOn = true;
		protocolAnswer = protocol;
		ElmProt prot = new ElmProt();
		prot.addTelegramWriter(new TelegramWriter()
		{
			@Override
			public int writeTelegram(char[] buffer)
			{
				return writeTelegram(buffer, 0, null);
			}

			@Override
			public int writeTelegram(char[] buffer, int type, Object id)
			{
				queue.add(new String(buffer).replaceAll("\\s+", "")
					.toUpperCase(Locale.US));
				return buffer.length;
			}
		});
		prot.reset();
		int guard = 0;
		while (!queue.isEmpty() && guard++ < 400)
		{
			String command = queue.remove(0);
			answer(prot, command, detection);
		}
		return prot;
	}

	/** what the adapter answers to one command */
	private void answer(ElmProt prot, String command, String[][] detection)
	{
		if (command.startsWith("AT"))
		{
			if ("ATH1".equals(command))
			{
				headersOn = true;
				send(prot, "OK");
				return;
			}
			if ("ATH0".equals(command))
			{
				headersOn = false;
				send(prot, "OK");
				return;
			}
			if ("ATZ".equals(command) || "ATWS".equals(command))
			{
				send(prot, "ELM327v1.5");
				return;
			}
			if ("ATDP".equals(command) || "ATDPN".equals(command))
			{
				send(prot, protocolAnswer);
				return;
			}
			send(prot, "OK");
			return;
		}
		toTheCar.add(command);
		int index = -1;
		if ("0100".equals(command))
		{
			index = 0;
		}
		else if ("0120".equals(command))
		{
			index = 1;
		}
		else if ("0140".equals(command))
		{
			index = 2;
		}
		if (index < 0 || index >= detection.length)
		{
			send(prot, "NODATA");
			return;
		}
		String[] lines = detection[index];
		for (String line : lines)
		{
			prot.handleTelegram((headersOn ? line : withoutHeader(line)).toCharArray());
		}
		prot.handleTelegram(">".toCharArray());
	}

	/** @return the line without the sender and the length byte */
	private static String withoutHeader(String line)
	{
		if (line.startsWith("18DAF1"))
		{
			return line.substring(10);
		}
		return line.substring(5);
	}

	private void send(ElmProt prot, String line)
	{
		prot.handleTelegram(line.toCharArray());
		prot.handleTelegram(">".toCharArray());
	}

	/** @return the fingerprint the app would build for this run */
	private String fingerprint(ElmProt prot)
	{
		List<String> addresses = SupportedPids.addresses();
		String address = TripService.engineAddress(addresses);
		String[] answers = new String[CarFingerprint.PIDS.length];
		for (int i = 0; i < answers.length; i++)
		{
			answers[i] = address.length() == 0 ? null
				: SupportedPids.answer(CarFingerprint.PIDS[i], address);
		}
		return CarFingerprint.of(prot.getAdapterProtocol(), answers);
	}

	@Test
	public void elevenBitEngineFirst()
	{
		ElmProt prot = run("AUTO,ISO15765-4(CAN11/500)", CAN_11_ENGINE_FIRST);
		assertTrue("the engine answered: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains(ENGINE_11));
		assertEquals("BE3EA813", SupportedPids.answer(0x00, ENGINE_11));
		assertTrue("the fingerprint carries the engine data: " + fingerprint(prot),
			fingerprint(prot).contains("00=BE3EA813"));
	}

	@Test
	public void elevenBitTransmissionFirst()
	{
		ElmProt prot = run("AUTO,ISO15765-4(CAN11/500)", CAN_11_TRANSMISSION_FIRST);
		assertTrue("the engine answered: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains(ENGINE_11));
		assertEquals("BE3EA813", SupportedPids.answer(0x00, ENGINE_11));
		assertTrue(fingerprint(prot).contains("00=BE3EA813"));
	}

	@Test
	public void theOrderDoesNotChangeTheFingerprintOnElevenBit()
	{
		String first = fingerprint(run("AUTO,ISO15765-4(CAN11/500)", CAN_11_ENGINE_FIRST));
		String second = fingerprint(run("AUTO,ISO15765-4(CAN11/500)",
			CAN_11_TRANSMISSION_FIRST));
		assertEquals(first, second);
	}

	@Test
	public void theOrderDoesNotChangeTheFingerprintOnTwentyNineBit()
	{
		String first = fingerprint(run("AUTO,ISO15765-4(CAN29/500)", CAN_29_ENGINE_FIRST));
		String second = fingerprint(run("AUTO,ISO15765-4(CAN29/500)",
			CAN_29_TRANSMISSION_FIRST));
		assertEquals(first, second);
		assertTrue("29 bit: " + first, first.contains("00=BE3EA813"));
	}

	@Test
	public void theAddressCarriesNoLengthByte()
	{
		run("AUTO,ISO15765-4(CAN11/500)", CAN_11_ENGINE_FIRST);
		assertTrue("the address is 7E8, not 7E806: " + SupportedPids.addresses(),
			SupportedPids.addresses().contains(ENGINE_11));
		assertTrue("no address with a length byte: " + SupportedPids.addresses(),
			!SupportedPids.addresses().contains("7E806"));
	}

	@Test
	public void oneComputerOnKLineSendsTheSameCommandsAsBefore()
	{
		// K-line: the answer carries no sender, so no fingerprint is invented and the
		// commands sent to the car are exactly the three the setup always sent
		run("AUTO,ISO9141-2", KLINE);
		assertEquals("no address is invented on K-line: " + SupportedPids.addresses(),
			0, SupportedPids.addresses().size());
		// 0160 is asked because the 0140 answer says more PIDs exist: that is the
		// setup's own rule, unchanged by this work
		assertEquals(java.util.Arrays.asList("0100", "0120", "0140", "0160"), toTheCar);
	}
}
