/*
 * Yaris Monitor - the view which draws the trip graph
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.List;

/**
 * Draws what {@link GraphPainter} works out, and turns the fingers into a window
 * of time: one finger drags the window, two fingers pinch it around the point
 * between them, and a tap puts the moment line where the finger is.
 * <p>
 * The drawing itself is not here: the shapes come from the painter, so the same
 * shapes are checked by a test and rendered to a picture without a phone. A tap
 * is a tap only when the finger moved less than the system's touch slop, and the
 * window never goes further than the trip plus a little room around it.
 */
public class TripGraphView extends View
{
	/** told when the window or the touched moment changes */
	public interface Listener
	{
		/**
		 * @param fromMs start of the visible window
		 * @param toMs end of the visible window
		 */
		void onWindowChanged(long fromMs, long toMs);

		/**
		 * @param hasTouch true while a moment is picked
		 * @param tsMs the moment
		 */
		void onTouchChanged(boolean hasTouch, long tsMs);
	}

	private final GraphPainter.Request request = new GraphPainter.Request();
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private Listener listener;

	/** the shortest window which can be zoomed into: ten seconds */
	public static final long MIN_WINDOW_MS = GraphGesture.MIN_WINDOW_MS;
	/** how far outside the trip the window may be dragged */
	public static final long OVERSCROLL_MS = GraphGesture.OVERSCROLL_MS;

	/** when the trip started and ended, for the limits of the window */
	private long tripFromMs;

	/** the window and the limits it may be moved within */
	private final GraphWindow window = new GraphWindow();
	private long tripToMs;
	private long tripStartMs;

	private float downX;
	private float downY;
	private long downFrom;
	private long downTo;
	private long downTouchMs;
	private boolean moved;
	private boolean pinching;
	private float pinchSpan;
	private long pinchFrom;
	private long pinchTo;
	private long pinchFocusMs;

	public TripGraphView(Context context)
	{
		super(context);
		init();
	}

	public TripGraphView(Context context, AttributeSet attrs)
	{
		super(context, attrs);
		init();
	}

	private void init()
	{
		setBackgroundColor(GraphPainter.COLOR_BACKGROUND);
		paint.setStyle(Paint.Style.FILL);
	}

	public void setListener(Listener newListener)
	{
		listener = newListener;
	}

	/**
	 * @param tripStartMs when the trip started, so the axis names the trip's time
	 */
	public void setTripStart(long tripStartMs)
	{
		this.tripStartMs = tripStartMs;
		request.tripStartMs = tripStartMs;
		invalidate();
	}

	/**
	 * @param text the sentence which says the data is one row per minute
	 */
	public void setPerMinuteText(String text)
	{
		request.perMinuteText = (text == null) ? "" : text;
		invalidate();
	}

	/**
	 * @param text what the hollow dots are: a value estimated while the throttle
	 *             moved, which the graph draws as a mark and not as a curve
	 */
	public void setEstimatedText(String text)
	{
		request.estimatedText = (text == null) ? "" : text;
		invalidate();
	}

	/**
	 * @param strips the variables to draw, one strip each
	 * @param marks the moments of the trip
	 * @param fromMs start of the window
	 * @param toMs end of the window
	 * @param demo true for a demo trip
	 * @param perMinute true when only per minute rows exist
	 */
	public void setData(List<GraphPainter.Strip> strips, List<TripMark> marks,
	                    long fromMs, long toMs, boolean demo, boolean perMinute)
	{
		request.strips.clear();
		request.strips.addAll(strips);
		request.marks.clear();
		request.marks.addAll(marks);
		request.fromMs = fromMs;
		request.toMs = toMs;
		request.demo = demo;
		request.perMinute = perMinute;
		request.tripStartMs = tripStartMs;
		// the window follows the new data, the limits are the trip's and stay put:
		// changing the variables after a zoom must not take the whole trip away
		window.setData(fromMs, toMs);
		tripFromMs = window.tripFromMs();
		tripToMs = window.tripToMs();
		invalidate();
	}

	/** @return the start of the visible window */
	public long getFromMs()
	{
		return request.fromMs;
	}

	/** @return the end of the visible window */
	public long getToMs()
	{
		return request.toMs;
	}

	/** @return the moment the finger is on, meaningless unless hasTouch() */
	public long getTouchMs()
	{
		return request.touchMs;
	}

	/** @return true while a moment is picked */
	public boolean hasTouch()
	{
		return request.hasTouch;
	}

	/**
	 * Show a window of time, kept inside the trip and the room around it.
	 *
	 * @param fromMs start
	 * @param toMs end
	 */
	public void setWindow(long fromMs, long toMs)
	{
		if (toMs <= fromMs)
		{
			return;
		}
		applyWindow(GraphGesture.clampWindow(fromMs, toMs - fromMs, tripFromMs, tripToMs));
	}

	/** the whole trip, which is what the window may be zoomed and dragged within */
	public void setTripLimits(long fromMs, long toMs)
	{
		window.setTripLimits(fromMs, toMs);
		tripFromMs = fromMs;
		tripToMs = toMs;
	}

	/** show a window which the gesture arithmetic has already worked out */
	private void applyWindow(long[] window)
	{
		request.fromMs = window[0];
		request.toMs = window[1];
		this.window.setWindow(window[0], window[1]);
		if (listener != null)
		{
			listener.onWindowChanged(request.fromMs, request.toMs);
		}
		invalidate();
	}

	/** @return the width the time is drawn on, which is what a drag moves over */
	private float plotWidth()
	{
		request.width = getWidth();
		request.height = getHeight();
		return GraphPainter.plotWidth(request);
	}

	/**
	 * Put the moment line somewhere, or take it away.
	 *
	 * @param hasTouch true to show it
	 * @param tsMs the moment
	 */
	public void setTouch(boolean hasTouch, long tsMs)
	{
		request.hasTouch = hasTouch;
		request.touchMs = tsMs;
		if (listener != null)
		{
			listener.onTouchChanged(hasTouch, tsMs);
		}
		invalidate();
	}

	@Override
	protected void onDraw(Canvas canvas)
	{
		super.onDraw(canvas);
		request.width = getWidth();
		request.height = getHeight();
		request.density = getResources().getDisplayMetrics().density;
		if (request.demo)
		{
			// the word is measured with the font that draws it, not estimated: an
			// estimate that comes out narrow would let it run off the right edge
			float demoSize = 9f * request.density;
			paint.setTextSize(demoSize);
			request.demoWidth = paint.measureText(request.demoText == null
				? "DEMO" : request.demoText);
		}
		// the place of the readings, which the curves may not leave
		float[] plot = GraphPainter.plotBounds(request, getResources().getDisplayMetrics().density);
		float plotLeft = plot[0];
		float plotTop = plot[1];
		float plotRight = plot[2];
		float plotBottom = plot[3];
		Paint.FontMetrics metrics = new Paint.FontMetrics();
		for (GraphPainter.Primitive shape : GraphPainter.paint(request))
		{
			paint.setColor(shape.color);
			switch (shape.kind)
			{
				case GraphPainter.LINE:
					paint.setStyle(Paint.Style.STROKE);
					paint.setStrokeWidth(Math.max(1f, shape.width));
					// a curve which runs past the edge of the plot when the window is
					// zoomed stays inside it: the plot is the place of the readings
					canvas.save();
					canvas.clipRect(plotLeft, plotTop, plotRight, plotBottom);
					canvas.drawLine(shape.x1, shape.y1, shape.x2, shape.y2, paint);
					canvas.restore();
					break;
				case GraphPainter.DOT:
					paint.setStyle(Paint.Style.STROKE);
					paint.setStrokeWidth(Math.max(1f, shape.size));
					canvas.save();
					canvas.clipRect(plotLeft, plotTop, plotRight, plotBottom);
					canvas.drawCircle(shape.x1, shape.y1, Math.max(1f, shape.width), paint);
					canvas.restore();
					break;
				case GraphPainter.RECT:
					paint.setStyle(Paint.Style.FILL);
					canvas.drawRect(shape.x1, shape.y1, shape.x2, shape.y2, paint);
					break;
				case GraphPainter.TEXT:
					paint.setStyle(Paint.Style.FILL);
					paint.setTextSize(shape.size);
					// the painter works with the top of the text, as a layout does:
					// the baseline is the top minus the ascent, not the top plus the
					// size, which put every word about a third of its height too low
					paint.getFontMetrics(metrics);
					canvas.drawText(shape.text, shape.x1, shape.y1 - metrics.ascent, paint);
					break;
				default:
					break;
			}
		}
	}

	@Override
	public boolean onTouchEvent(MotionEvent event)
	{
		int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
		switch (event.getActionMasked())
		{
			case MotionEvent.ACTION_DOWN:
				downX = event.getX();
				downY = event.getY();
				downFrom = request.fromMs;
				downTo = request.toMs;
				downTouchMs = request.touchMs;
				moved = false;
				pinching = false;
				return true;

			case MotionEvent.ACTION_POINTER_DOWN:
				if (event.getPointerCount() >= 2)
				{
					pinching = true;
					pinchSpan = spanOf(event);
					pinchFrom = request.fromMs;
					pinchTo = request.toMs;
					pinchFocusMs = GraphPainter.timeAt((event.getX(0) + event.getX(1)) / 2f,
						request);
				}
				return true;

			case MotionEvent.ACTION_MOVE:
				if (pinching && event.getPointerCount() >= 2)
				{
					applyWindow(GraphGesture.windowAfterPinch(pinchFrom, pinchTo,
						pinchFocusMs, pinchSpan, spanOf(event), tripFromMs, tripToMs));
					moved = true;
					return true;
				}
				float dx = event.getX() - downX;
				float dy = event.getY() - downY;
				if (!GraphGesture.isTap(dx, dy, slop))
				{
					moved = true;
					applyWindow(GraphGesture.windowAfterDrag(downFrom, downTo, dx,
						plotWidth(), tripFromMs, tripToMs));
				}
				return true;

			case MotionEvent.ACTION_UP:
				if (!moved)
				{
					// a tap picks the moment under the finger, from the same mapping
					// every other shape uses
					request.width = getWidth();
					request.height = getHeight();
					setTouch(true, GraphPainter.timeAt(event.getX(), request));
				}
				pinching = false;
				return true;

			case MotionEvent.ACTION_POINTER_UP:
				// one finger lifted: the drag starts again from the finger which is
				// still down, so the pinch is not undone by the next move
				pinching = false;
				if (event.getPointerCount() >= 2)
				{
					// the drag starts again from the finger which is still down, so
					// the next move goes on from this window and not from the old one
					int lifted = event.getActionIndex();
					downX = GraphGesture.remainingX(lifted, event.getX(0), event.getX(1));
					downY = GraphGesture.remainingY(lifted, event.getY(0), event.getY(1));
					downFrom = request.fromMs;
					downTo = request.toMs;
					moved = true;
				}
				return true;

			default:
				return super.onTouchEvent(event);
		}
	}

	private static float spanOf(MotionEvent event)
	{
		if (event.getPointerCount() < 2)
		{
			return 0f;
		}
		return Math.abs(event.getX(1) - event.getX(0));
	}
}
