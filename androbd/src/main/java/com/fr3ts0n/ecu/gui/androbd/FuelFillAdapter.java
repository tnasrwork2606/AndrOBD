/*
 * Yaris Monitor - the list of fills, with a delete per row
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One fill up per row, newest first, each with a delete button. Deleting asks
 * first: a fill is the only record of what actually went into the tank, and the
 * calibration is worked out from it.
 */
public class FuelFillAdapter extends BaseAdapter
{
	/** told when the user asks to delete a fill */
	public interface OnDeleteListener
	{
		void onDelete(FuelFill fill);
	}

	private final Context context;
	private final List<FuelFill> fills = new ArrayList<FuelFill>();
	private OnDeleteListener deleteListener;

	public FuelFillAdapter(Context context)
	{
		this.context = context;
	}

	public void setOnDeleteListener(OnDeleteListener listener)
	{
		deleteListener = listener;
	}

	public void setFills(List<FuelFill> newFills)
	{
		fills.clear();
		if (newFills != null)
		{
			fills.addAll(newFills);
		}
		notifyDataSetChanged();
	}

	@Override
	public int getCount()
	{
		return fills.size();
	}

	@Override
	public Object getItem(int position)
	{
		return fills.get(position);
	}

	@Override
	public long getItemId(int position)
	{
		return fills.get(position).id;
	}

	@Override
	public View getView(int position, View convertView, ViewGroup parent)
	{
		View view = convertView;
		if (view == null)
		{
			view = LayoutInflater.from(context).inflate(R.layout.row_fill, parent, false);
		}
		final FuelFill fill = fills.get(position);

		StringBuilder text = new StringBuilder();
		text.append(android.text.format.DateFormat.format("dd MMM HH:mm", fill.tsMs))
			.append("   ")
			.append(String.format(Locale.getDefault(), "%.2f", Double.valueOf(fill.litres)))
			.append(" L");
		if (fill.fullTank)
		{
			text.append("  *");
		}
		TextView label = (TextView) view.findViewById(R.id.fill_text);
		if (label != null)
		{
			label.setText(text.toString());
		}

		ImageButton delete = (ImageButton) view.findViewById(R.id.fill_delete);
		if (delete != null)
		{
			delete.setOnClickListener(new View.OnClickListener()
			{
				@Override
				public void onClick(View v)
				{
					if (deleteListener != null)
					{
						deleteListener.onDelete(fill);
					}
				}
			});
		}
		return view;
	}
}
