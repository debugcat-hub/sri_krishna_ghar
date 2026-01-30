package com.example.billing_app;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.DatePicker;
import android.widget.ListView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class SalesActivity extends AppCompatActivity {

    private TextView tvTotalSales, tvNetSales, tvCommission, tvSelectedDate;
    private Button btnToday, btnSelectDate;
    private ListView listViewSales;
    private SalesAdapter salesAdapter;
    private DatabaseHelper databaseHelper;

    private String selectedDate;
    private Calendar calendar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sales);

        databaseHelper = new DatabaseHelper(this);
        calendar = Calendar.getInstance();

        initializeViews();
        setupListeners();

        // Show today's sales by default
        showTodaySales();
    }

    private void initializeViews() {
        tvTotalSales = findViewById(R.id.tvTotalSales);
        tvNetSales = findViewById(R.id.tvNetSales);
        tvCommission = findViewById(R.id.tvCommission);
        tvSelectedDate = findViewById(R.id.tvSelectedDate);
        btnToday = findViewById(R.id.btnToday);
        btnSelectDate = findViewById(R.id.btnSelectDate);
        listViewSales = findViewById(R.id.listViewSales);
    }

    private void setupListeners() {
        btnToday.setOnClickListener(v -> showTodaySales());

        btnSelectDate.setOnClickListener(v -> showDatePicker());
    }

    private void showTodaySales() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        selectedDate = sdf.format(new Date());

        tvSelectedDate.setText("Date: " + formatDateForDisplay(selectedDate));

        DailyTotal todayTotal = databaseHelper.getTodayTotal();

        // Display all values
        tvTotalSales.setText(String.format(Locale.getDefault(), "Gross Sale: ₹%.0f", todayTotal.getTotal()));
        tvCommission.setText(String.format(Locale.getDefault(), "Commission (20%%): ₹%.0f", todayTotal.getCommission()));
        tvNetSales.setText(String.format(Locale.getDefault(), "Net Sale: ₹%.0f", todayTotal.getNetAmount()));

        SalesSummary todaySales = databaseHelper.getSalesByDate(selectedDate, selectedDate);
        salesAdapter = new SalesAdapter(this, todaySales.getSalesList());
        listViewSales.setAdapter(salesAdapter);
    }

    private void showDatePicker() {
        DatePickerDialog datePickerDialog = new DatePickerDialog(
                this,
                new DatePickerDialog.OnDateSetListener() {
                    @Override
                    public void onDateSet(DatePicker view, int year, int month, int dayOfMonth) {
                        calendar.set(Calendar.YEAR, year);
                        calendar.set(Calendar.MONTH, month);
                        calendar.set(Calendar.DAY_OF_MONTH, dayOfMonth);

                        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
                        selectedDate = sdf.format(calendar.getTime());

                        tvSelectedDate.setText("Date: " + formatDateForDisplay(selectedDate));

                        SalesSummary dateSales = databaseHelper.getSalesByDate(selectedDate, selectedDate);

                        // Display all values
                        tvTotalSales.setText(String.format(Locale.getDefault(), "Gross Sale: ₹%.0f", dateSales.getTotalAmount()));
                        tvCommission.setText(String.format(Locale.getDefault(), "Commission (20%%): ₹%.0f", dateSales.getTotalCommission()));
                        tvNetSales.setText(String.format(Locale.getDefault(), "Net Sale: ₹%.0f", dateSales.getNetAmount()));

                        salesAdapter = new SalesAdapter(SalesActivity.this, dateSales.getSalesList());
                        listViewSales.setAdapter(salesAdapter);
                    }
                },
                calendar.get(Calendar.YEAR),
                calendar.get(Calendar.MONTH),
                calendar.get(Calendar.DAY_OF_MONTH)
        );

        datePickerDialog.show();
    }

    private String formatDateForDisplay(String dateString) {
        try {
            SimpleDateFormat inputFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
            SimpleDateFormat outputFormat = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault());
            Date date = inputFormat.parse(dateString);
            return outputFormat.format(date);
        } catch (Exception e) {
            return dateString;
        }
    }
}