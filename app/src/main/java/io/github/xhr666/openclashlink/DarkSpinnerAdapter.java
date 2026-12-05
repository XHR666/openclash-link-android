package io.github.xhr666.openclashlink;

import android.content.Context;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import java.util.Arrays;

/** Dark, compact spinner rows; avoids the default light Material popup. */
public class DarkSpinnerAdapter extends ArrayAdapter<CharSequence> {
    public DarkSpinnerAdapter(Context context, int arrayRes) {
        super(context, 0, Arrays.asList(context.getResources().getTextArray(arrayRes)));
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        return row(position, convertView, false);
    }

    @Override
    public View getDropDownView(int position, View convertView, ViewGroup parent) {
        return row(position, convertView, true);
    }

    private View row(int position, View convertView, boolean dropDown) {
        TextView tv;
        if (convertView instanceof TextView) {
            tv = (TextView) convertView;
        } else {
            tv = new TextView(getContext());
            tv.setTextSize(14);
            tv.setPadding(Ui.dp(getContext(), 12), Ui.dp(getContext(), 11),
                    Ui.dp(getContext(), 12), Ui.dp(getContext(), 11));
            tv.setMinHeight(Ui.dp(getContext(), 44));
            tv.setGravity(android.view.Gravity.CENTER_VERTICAL);
        }
        tv.setText(getItem(position));
        tv.setTextColor(Color.parseColor("#E8EEF6"));
        tv.setBackgroundColor(Color.parseColor(dropDown ? "#1A222C" : "#0F151D"));
        return tv;
    }
}
