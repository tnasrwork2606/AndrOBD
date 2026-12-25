package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The graph screen's own layout, read from the file the app ships: every button
 * has to be at least 48dp tall and 48dp wide, and the graph has to take the
 * room that is left. The file is read as text, so the check runs without a
 * phone and against the real layout, not a copy of it.
 */
public class GraphLayoutTest
{
	private static final File LAYOUT =
		new File("src/main/res/layout/activity_trip_graph.xml");
	private static final File COCKPIT =
		new File("src/main/res/layout/activity_cockpit.xml");

	private String read(File file) throws IOException
	{
		File found = file;
		if (!found.exists())
		{
			// the test may run from the module directory or from the repository root
			found = new File("androbd/" + file.getPath());
		}
		assertTrue("the layout file is there: " + found.getAbsolutePath(), found.exists());
		return new String(Files.readAllBytes(found.toPath()), Charset.forName("UTF-8"));
	}

	private static List<String> elements(String xml, String name)
	{
		List<String> found = new ArrayList<String>();
		Matcher matcher = Pattern.compile("<" + name + "\\b[^>]*>", Pattern.DOTALL)
			.matcher(xml);
		while (matcher.find())
		{
			found.add(matcher.group());
		}
		return found;
	}

	private static String attribute(String element, String name)
	{
		Matcher matcher = Pattern.compile("android:" + name + "=\"([^\"]*)\"")
			.matcher(element);
		return matcher.find() ? matcher.group(1) : "";
	}

	/** @return the dp of a dimension, or -1 when it is not a plain dp value */
	private static float dp(String value)
	{
		if (value != null && value.endsWith("dp"))
		{
			try
			{
				return Float.parseFloat(value.substring(0, value.length() - 2));
			}
			catch (NumberFormatException ex)
			{
				return -1f;
			}
		}
		return -1f;
	}

	@Test
	public void everyButtonOnTheGraphIsAtLeast48dp() throws IOException
	{
		String xml = read(LAYOUT);
		List<String> buttons = elements(xml, "Button");
		assertTrue("the graph screen has its buttons", buttons.size() >= 4);
		for (String button : buttons)
		{
			String id = attribute(button, "id");
			float height = dp(attribute(button, "layout_height"));
			assertTrue(id + " is 48dp tall, was " + attribute(button, "layout_height"),
				height >= 48f);
			float width = dp(attribute(button, "layout_width"));
			float minWidth = dp(attribute(button, "minWidth"));
			assertTrue(id + " is at least 48dp wide, was " + attribute(button, "layout_width")
					+ " and " + attribute(button, "minWidth"),
				width >= 48f || minWidth >= 48f);
		}
	}

	@Test
	public void theGraphTakesTheRoomTheButtonsLeave() throws IOException
	{
		String xml = read(LAYOUT);
		List<String> graphs = elements(xml, "com.fr3ts0n.ecu.gui.androbd.TripGraphView");
		assertTrue("the graph view is in the layout", graphs.size() == 1);
		String graph = graphs.get(0);
		assertTrue("the graph takes the height that is left",
			"0dp".equals(attribute(graph, "layout_height")));
		assertTrue("and it is given the weight",
			"1".equals(attribute(graph, "layout_weight")));
	}

	@Test
	public void theCockpitCarriesTheMarkButtonAt48dp() throws IOException
	{
		// G2 made it a round ImageButton with a flag icon and no text, so the button
		// to look for is the ImageButton; the 48dp rule and the rule that there is
		// exactly one mark button are unchanged
		String xml = read(COCKPIT);
		List<String> buttons = elements(xml, "ImageButton");
		int marks = 0;
		for (String button : buttons)
		{
			String id = attribute(button, "id");
			if (id == null || !id.contains("mark"))
			{
				continue;
			}
			marks++;
			assertTrue(id + " is 48dp tall, was " + attribute(button, "layout_height"),
				dp(attribute(button, "layout_height")) >= 48f);
			assertTrue(id + " is 48dp wide, was " + attribute(button, "layout_width"),
				dp(attribute(button, "layout_width")) >= 48f);
			assertTrue(id + " shows a flag icon, not text",
				attribute(button, "text").isEmpty() && !attribute(button, "src").isEmpty());
			assertTrue(id + " has a content description",
				!attribute(button, "contentDescription").isEmpty());
		}
		assertTrue("the cockpit has exactly one mark button", marks == 1);
	}
}
