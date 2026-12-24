/*
 * Yaris Monitor - the dashboard gauge, with a needle that can be taken away
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.util.AttributeSet;

import com.github.anastr.speedviewlib.AwesomeSpeedometer;
import com.github.anastr.speedviewlib.components.indicators.Indicator;
import com.github.anastr.speedviewlib.components.indicators.NoIndicator;

/**
 * A gauge whose needle can be taken away.
 * <p>
 * While the answers have stopped, a dimmed needle still points at an old speed and
 * can be read as a real one, so the needle is removed altogether and comes back
 * only with a new live answer. The dial, the scale and the "--" stay, so the gauge
 * still says what it is waiting for.
 */
public class YarisSpeedometer extends AwesomeSpeedometer
{
	/** the needle the gauge was built with */
	private Indicator<?> needle;

	public YarisSpeedometer(Context context, AttributeSet attributes)
	{
		super(context, attributes);
		needle = getIndicator();
	}

	public YarisSpeedometer(Context context, AttributeSet attributes, int style)
	{
		super(context, attributes, style);
		needle = getIndicator();
	}

	/**
	 * @param visible true to show the needle, false to take it away while the
	 *                answers have stopped
	 */
	public void setNeedleVisible(boolean visible)
	{
		if (visible)
		{
			if (needle != null && getIndicator() != needle)
			{
				setIndicator(needle);
			}
		}
		else if (!(getIndicator() instanceof NoIndicator))
		{
			setIndicator(new NoIndicator(getContext()));
		}
	}

	/** @return true while the needle is drawn */
	public boolean isNeedleVisible()
	{
		return !(getIndicator() instanceof NoIndicator);
	}
}
