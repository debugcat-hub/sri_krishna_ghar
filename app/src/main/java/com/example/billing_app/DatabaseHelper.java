package com.example.billing_app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public class DatabaseHelper extends SQLiteOpenHelper {
    private static final String DATABASE_NAME = "srikrishnaghar.db";
    private static final int DATABASE_VERSION = 2; // Incremented version

    // Table for sales
    public static final String TABLE_SALES = "sales";
    public static final String COLUMN_ID = "id";
    public static final String COLUMN_DATE_TIME = "date_time";
    public static final String COLUMN_ITEMS = "items";
    public static final String COLUMN_TOTAL = "total";
    public static final String COLUMN_COMMISSION = "commission"; // Added commission column

    // Table for daily total
    public static final String TABLE_DAILY_TOTAL = "daily_total";
    public static final String COLUMN_DAY_DATE = "day_date";
    public static final String COLUMN_DAY_TOTAL = "day_total";
    public static final String COLUMN_DAY_COMMISSION = "day_commission"; // Added commission column

    public DatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        // Create sales table with commission
        String CREATE_SALES_TABLE = "CREATE TABLE " + TABLE_SALES + "("
                + COLUMN_ID + " INTEGER PRIMARY KEY AUTOINCREMENT,"
                + COLUMN_DATE_TIME + " TEXT,"
                + COLUMN_ITEMS + " TEXT,"
                + COLUMN_TOTAL + " REAL,"
                + COLUMN_COMMISSION + " REAL"
                + ")";
        db.execSQL(CREATE_SALES_TABLE);

        // Create daily total table with commission
        String CREATE_DAILY_TOTAL_TABLE = "CREATE TABLE " + TABLE_DAILY_TOTAL + "("
                + COLUMN_ID + " INTEGER PRIMARY KEY AUTOINCREMENT,"
                + COLUMN_DAY_DATE + " TEXT UNIQUE,"
                + COLUMN_DAY_TOTAL + " REAL,"
                + COLUMN_DAY_COMMISSION + " REAL"
                + ")";
        db.execSQL(CREATE_DAILY_TOTAL_TABLE);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            // Add commission columns
            db.execSQL("ALTER TABLE " + TABLE_SALES + " ADD COLUMN " + COLUMN_COMMISSION + " REAL DEFAULT 0");
            db.execSQL("ALTER TABLE " + TABLE_DAILY_TOTAL + " ADD COLUMN " + COLUMN_DAY_COMMISSION + " REAL DEFAULT 0");
        }
    }

    // Calculate commission (20% deduction)
    private double calculateCommission(double total) {
        return total * 0.20; // 20% commission
    }

    // Calculate net amount after commission
    private double calculateNetAmount(double total) {
        return total - calculateCommission(total);
    }

    // Add a sale
    public long addSale(String items, double total) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();

        String dateTime = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date());
        String dayDate = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());

        double commission = calculateCommission(total);
        double netAmount = calculateNetAmount(total);

        values.put(COLUMN_DATE_TIME, dateTime);
        values.put(COLUMN_ITEMS, items);
        values.put(COLUMN_TOTAL, total);
        values.put(COLUMN_COMMISSION, commission);

        // Insert sale
        long saleId = db.insert(TABLE_SALES, null, values);

        // Update daily total
        updateDailyTotal(dayDate, total, commission);

        db.close();
        return saleId;
    }

    // Update daily total
    private void updateDailyTotal(String dayDate, double saleAmount, double commission) {
        SQLiteDatabase db = this.getWritableDatabase();

        // Check if daily total exists for today
        String query = "SELECT * FROM " + TABLE_DAILY_TOTAL +
                " WHERE " + COLUMN_DAY_DATE + " = ?";
        Cursor cursor = db.rawQuery(query, new String[]{dayDate});

        if (cursor.moveToFirst()) {
            // Update existing
            double currentTotal = cursor.getDouble(cursor.getColumnIndex(COLUMN_DAY_TOTAL));
            double currentCommission = cursor.getDouble(cursor.getColumnIndex(COLUMN_DAY_COMMISSION));

            double newTotal = currentTotal + saleAmount;
            double newCommission = currentCommission + commission;

            ContentValues values = new ContentValues();
            values.put(COLUMN_DAY_TOTAL, newTotal);
            values.put(COLUMN_DAY_COMMISSION, newCommission);

            db.update(TABLE_DAILY_TOTAL, values,
                    COLUMN_DAY_DATE + " = ?", new String[]{dayDate});
        } else {
            // Insert new
            ContentValues values = new ContentValues();
            values.put(COLUMN_DAY_DATE, dayDate);
            values.put(COLUMN_DAY_TOTAL, saleAmount);
            values.put(COLUMN_DAY_COMMISSION, commission);

            db.insert(TABLE_DAILY_TOTAL, null, values);
        }

        cursor.close();
        db.close();
    }

    // Get all sales
    public ArrayList<Sale> getAllSales() {
        ArrayList<Sale> salesList = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();

        String query = "SELECT * FROM " + TABLE_SALES +
                " ORDER BY " + COLUMN_DATE_TIME + " DESC";
        Cursor cursor = db.rawQuery(query, null);

        if (cursor.moveToFirst()) {
            do {
                Sale sale = new Sale();
                sale.setId(cursor.getInt(cursor.getColumnIndex(COLUMN_ID)));
                sale.setDateTime(cursor.getString(cursor.getColumnIndex(COLUMN_DATE_TIME)));
                sale.setItems(cursor.getString(cursor.getColumnIndex(COLUMN_ITEMS)));
                sale.setTotal(cursor.getDouble(cursor.getColumnIndex(COLUMN_TOTAL)));
                sale.setCommission(cursor.getDouble(cursor.getColumnIndex(COLUMN_COMMISSION)));
                sale.setNetAmount(calculateNetAmount(sale.getTotal()));

                salesList.add(sale);
            } while (cursor.moveToNext());
        }

        cursor.close();
        db.close();
        return salesList;
    }

    // Get today's total
    public DailyTotal getTodayTotal() {
        SQLiteDatabase db = this.getReadableDatabase();
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());

        String query = "SELECT * FROM " + TABLE_DAILY_TOTAL +
                " WHERE " + COLUMN_DAY_DATE + " = ?";

        Cursor cursor = db.rawQuery(query, new String[]{today});

        DailyTotal dailyTotal = new DailyTotal();
        if (cursor.moveToFirst()) {
            dailyTotal.setDate(cursor.getString(cursor.getColumnIndex(COLUMN_DAY_DATE)));
            dailyTotal.setTotal(cursor.getDouble(cursor.getColumnIndex(COLUMN_DAY_TOTAL)));
            dailyTotal.setCommission(cursor.getDouble(cursor.getColumnIndex(COLUMN_DAY_COMMISSION)));
            dailyTotal.setNetAmount(dailyTotal.getTotal() - dailyTotal.getCommission());
        } else {
            dailyTotal.setDate(today);
            dailyTotal.setTotal(0);
            dailyTotal.setCommission(0);
            dailyTotal.setNetAmount(0);
        }

        cursor.close();
        db.close();
        return dailyTotal;
    }

    // Get sales by date range
    public SalesSummary getSalesByDate(String startDate, String endDate) {
        SQLiteDatabase db = this.getReadableDatabase();

        String query = "SELECT * FROM " + TABLE_SALES +
                " WHERE " + COLUMN_DATE_TIME + " BETWEEN ? AND ?" +
                " ORDER BY " + COLUMN_DATE_TIME + " DESC";

        Cursor cursor = db.rawQuery(query, new String[]{startDate + " 00:00:00", endDate + " 23:59:59"});

        ArrayList<Sale> salesList = new ArrayList<>();
        double totalAmount = 0;
        double totalCommission = 0;

        if (cursor.moveToFirst()) {
            do {
                Sale sale = new Sale();
                sale.setId(cursor.getInt(cursor.getColumnIndex(COLUMN_ID)));
                sale.setDateTime(cursor.getString(cursor.getColumnIndex(COLUMN_DATE_TIME)));
                sale.setItems(cursor.getString(cursor.getColumnIndex(COLUMN_ITEMS)));
                sale.setTotal(cursor.getDouble(cursor.getColumnIndex(COLUMN_TOTAL)));
                sale.setCommission(cursor.getDouble(cursor.getColumnIndex(COLUMN_COMMISSION)));
                sale.setNetAmount(calculateNetAmount(sale.getTotal()));

                salesList.add(sale);
                totalAmount += sale.getTotal();
                totalCommission += sale.getCommission();

            } while (cursor.moveToNext());
        }

        cursor.close();

        // Get daily total for the date range
        String dailyQuery = "SELECT SUM(" + COLUMN_DAY_TOTAL + ") as total_sum, " +
                "SUM(" + COLUMN_DAY_COMMISSION + ") as commission_sum " +
                "FROM " + TABLE_DAILY_TOTAL +
                " WHERE " + COLUMN_DAY_DATE + " BETWEEN ? AND ?";

        Cursor dailyCursor = db.rawQuery(dailyQuery, new String[]{startDate, endDate});

        if (dailyCursor.moveToFirst()) {
            totalAmount = dailyCursor.getDouble(dailyCursor.getColumnIndex("total_sum"));
            totalCommission = dailyCursor.getDouble(dailyCursor.getColumnIndex("commission_sum"));
        }

        dailyCursor.close();
        db.close();

        SalesSummary summary = new SalesSummary();
        summary.setSalesList(salesList);
        summary.setTotalAmount(totalAmount);
        summary.setTotalCommission(totalCommission);
        summary.setNetAmount(totalAmount - totalCommission);

        return summary;
    }

    // Clear all sales
    public void clearAllSales() {
        SQLiteDatabase db = this.getWritableDatabase();
        db.delete(TABLE_SALES, null, null);
        db.delete(TABLE_DAILY_TOTAL, null, null);
        db.close();
    }
}