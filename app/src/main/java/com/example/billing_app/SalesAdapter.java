package com.example.billing_app;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public class SalesAdapter extends ArrayAdapter<Sale> {

    private Context context;
    private ArrayList<Sale> salesList;

    public SalesAdapter(Context context, ArrayList<Sale> salesList) {
        super(context, R.layout.list_item_sale, salesList);
        this.context = context;
        this.salesList = salesList;
    }

    @NonNull
    @Override
    public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(context).inflate(R.layout.list_item_sale, parent, false);
        }

        Sale sale = salesList.get(position);

        TextView tvDateTime = convertView.findViewById(R.id.tvDateTime);
        TextView tvItems = convertView.findViewById(R.id.tvItems);
        TextView tvGrossAmount = convertView.findViewById(R.id.tvGrossAmount);
        TextView tvCommission = convertView.findViewById(R.id.tvCommission);
        TextView tvNetAmount = convertView.findViewById(R.id.tvNetAmount);

        // Format date and time
        String dateTime = formatDateTime(sale.getDateTime());

        tvDateTime.setText(dateTime);
        tvItems.setText(sale.getItems());
        tvGrossAmount.setText(String.format(Locale.getDefault(), "Gross: ₹%.0f", sale.getTotal()));
        tvCommission.setText(String.format(Locale.getDefault(), "Commission: ₹%.0f", sale.getCommission()));
        tvNetAmount.setText(String.format(Locale.getDefault(), "Net: ₹%.0f", sale.getNetAmount()));

        return convertView;
    }

    private String formatDateTime(String dateTime) {
        try {
            SimpleDateFormat inputFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
            SimpleDateFormat outputFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault());
            Date date = inputFormat.parse(dateTime);
            return outputFormat.format(date);
        } catch (Exception e) {
            return dateTime;
        }
    }
}