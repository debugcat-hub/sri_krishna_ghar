package com.example.billing_app;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "MainActivity";

    // Server configuration
    private static final String SERVER_URL = "https://server-skg.onrender.com";
    private static final String API_KEY = "ecbac5ba9accd36461e95cd43930415fea7149dcb7e684e625b907a2f4e537cc";

    // UI elements
    private TextView tvItems, tvTotal, tvStatus, tvDashboard;
    private Button btnClear, btnPrint, btnTotalSale;

    // Billing variables
    private ArrayList<String> selectedItems = new ArrayList<>();
    private double totalAmount = 0;

    // Database
    private DatabaseHelper databaseHelper;

    // Dashboard stats
    private int tokensCreatedToday = 0;
    private int billsPrintedToday = 0;
    private int pendingCustomerBills = 0;

    // Track pending token numbers
    private Set<String> pendingTokenNumbers = new LinkedHashSet<>();
    private BroadcastReceiver dashboardUpdateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if ("UPDATE_DASHBOARD".equals(action)) {
                String eventType = intent.getStringExtra("eventType");
                String tokenNumber = intent.getStringExtra("tokenNumber");

                Log.d(TAG, "Dashboard update: " + eventType + " - Token: " + tokenNumber);

                if ("TOKEN_PRINTED".equals(eventType)) {
                    // Add token to pending list
                    pendingTokenNumbers.add(tokenNumber);
                    tokensCreatedToday++;
                } else if ("CUSTOMER_BILL_PRINTED".equals(eventType)) {
                    // Remove token from pending list
                    pendingTokenNumbers.remove(tokenNumber);
                    pendingCustomerBills--;
                    if (pendingCustomerBills < 0) pendingCustomerBills = 0;
                    billsPrintedToday++;
                } else if ("CUSTOMER_BILL_QUEUED".equals(eventType)) {
                    pendingCustomerBills++;
                }

                updateDashboard();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Log.d(TAG, "=== MainActivity Created ===");

        // Request permissions first
        requestAllPermissions();

        // Initialize database
        databaseHelper = new DatabaseHelper(this);

        // Initialize UI
        initializeViews();

        // Setup button listeners
        setupButtonListeners();

        // Start services
        startServices();

        // Register broadcast receiver
        IntentFilter filter = new IntentFilter("UPDATE_DASHBOARD");
        LocalBroadcastManager.getInstance(this).registerReceiver(dashboardUpdateReceiver, filter);

        // Initial dashboard update
        updateDashboard();
    }

    private void requestAllPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ArrayList<String> permissions = new ArrayList<>();

            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.BLUETOOTH_SCAN);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    permissions.add(Manifest.permission.POST_NOTIFICATIONS);
                }
            }

            if (!permissions.isEmpty()) {
                ActivityCompat.requestPermissions(this, permissions.toArray(new String[0]), 100);
            }
        }
    }

    private void startServices() {
        Log.d(TAG, "Starting services...");

        // Start PrintService (handles ALL printing with priority queue)
        Intent printServiceIntent = new Intent(this, PrintService.class);
        printServiceIntent.setAction(PrintService.ACTION_START_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(printServiceIntent);
        } else {
            startService(printServiceIntent);
        }
        Log.d(TAG, "✅ PrintService started");

        // Start PaymentMonitorService (monitors server for payments)
        Intent monitorServiceIntent = new Intent(this, PaymentMonitorService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(monitorServiceIntent);
        } else {
            startService(monitorServiceIntent);
        }
        Log.d(TAG, "✅ PaymentMonitorService started");

        showToast("Services started - Ready!");
    }

    private void initializeViews() {
        tvItems = findViewById(R.id.tvItems);
        tvTotal = findViewById(R.id.tvTotal);
        tvStatus = findViewById(R.id.myLabel);
        tvDashboard = findViewById(R.id.tvDashboard);

        btnClear = findViewById(R.id.btnClear);
        btnPrint = findViewById(R.id.btnPrint);
        btnTotalSale = findViewById(R.id.btnTotalSale);

        // Hide connect button (not needed with services)
        Button btnConnect = findViewById(R.id.btnConnect);
        if (btnConnect != null) {
            btnConnect.setVisibility(android.view.View.GONE);
        }

        tvStatus.setText("Ready - Services running");
    }

    private void setupButtonListeners() {
        // Price buttons
        int[] priceButtons = {
                R.id.btn100, R.id.btn130, R.id.btn120, R.id.btn140,
                R.id.btn150, R.id.btn160, R.id.btn180,
                R.id.btn5, R.id.btn10, R.id.btn20, R.id.btn30,
                R.id.btn40, R.id.btn50, R.id.btn70, R.id.btn80,
                R.id.btn3, R.id.btn4
        };

        for (int buttonId : priceButtons) {
            Button button = findViewById(buttonId);
            button.setOnClickListener(v -> addItem(button.getText().toString()));
        }

        // Clear button
        btnClear.setOnClickListener(v -> clearBill());

        // Print button - Creates token and queues shopkeeper copy
        btnPrint.setOnClickListener(v -> {
            if (selectedItems.isEmpty()) {
                showToast("Add items first!");
                return;
            }

            final String tokenNumber = generateTokenNumber();

            tvStatus.setText("Creating token #" + tokenNumber + "...");
            btnPrint.setEnabled(false);

            // Send token to server
            sendTokenToServer(tokenNumber, totalAmount, selectedItems, new ServerCallback() {
                @Override
                public void onSuccess() {
                    runOnUiThread(() -> {
                        try {
                            // Save to database
                            saveBillToDatabase();

                            // Queue shopkeeper copy for printing (PRIORITY 1)
                            queueShopkeeperCopy(tokenNumber, totalAmount, selectedItems);

                            showToast("✅ Token #" + tokenNumber + " created!\n📋 Queued for printing (Priority 1)");
                            tvStatus.setText("Token #" + tokenNumber + " queued - Priority 1");

                            // Clear for next customer
                            clearBill();
                            btnPrint.setEnabled(true);

                        } catch (Exception e) {
                            Log.e(TAG, "Error: " + e.getMessage());
                            tvStatus.setText("Error: " + e.getMessage());
                            btnPrint.setEnabled(true);
                        }
                    });
                }

                @Override
                public void onError(String error) {
                    runOnUiThread(() -> {
                        showToast("Failed: " + error);
                        tvStatus.setText("Error: " + error);
                        btnPrint.setEnabled(true);
                    });
                }
            });
        });

        // Total Sale button
        btnTotalSale.setOnClickListener(v -> {
            Intent intent = new Intent(MainActivity.this, SalesActivity.class);
            startActivity(intent);
        });
    }

    // Queue shopkeeper copy for printing with HIGH priority
    private void queueShopkeeperCopy(String tokenNumber, double amount, ArrayList<String> items) {
        try {
            JSONObject printData = new JSONObject();
            printData.put("type", "TOKEN_BILL");
            printData.put("priority", 1); // HIGH PRIORITY
            printData.put("tokenNumber", tokenNumber);
            printData.put("amount", amount);

            JSONArray itemsArray = new JSONArray();
            for (String item : items) {
                itemsArray.put(item);
            }
            printData.put("items", itemsArray);

            SimpleDateFormat timeSdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
            SimpleDateFormat dateSdf = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault());
            printData.put("time", timeSdf.format(new Date()));
            printData.put("date", dateSdf.format(new Date()));

            // Send to PrintService
            Intent printIntent = new Intent(this, PrintService.class);
            printIntent.setAction(PrintService.ACTION_QUEUE_PRINT_JOB);
            printIntent.putExtra(PrintService.EXTRA_PRINT_DATA, printData.toString());

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(printIntent);
            } else {
                startService(printIntent);
            }

            Log.d(TAG, "✅ Shopkeeper copy queued for token #" + tokenNumber);

        } catch (Exception e) {
            Log.e(TAG, "Error queuing shopkeeper copy: " + e.getMessage());
        }
    }

    private String generateTokenNumber() {
        Random random = new Random();
        return String.valueOf(1000 + random.nextInt(9000));
    }

    interface ServerCallback {
        void onSuccess();
        void onError(String error);
    }

    private void sendTokenToServer(String tokenNumber, double amount,
                                   ArrayList<String> items, ServerCallback callback) {
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                String fullUrl = SERVER_URL + "/api/create-token";
                Log.d(TAG, "Creating token: " + fullUrl);

                URL url = new URL(fullUrl);
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setRequestProperty("x-api-key", API_KEY);
                connection.setDoOutput(true);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);

                JSONObject json = new JSONObject();
                json.put("token_number", tokenNumber);
                json.put("amount", amount);

                JSONArray itemsArray = new JSONArray();
                for (String item : items) {
                    itemsArray.put(item);
                }
                json.put("items", itemsArray);

                OutputStream os = connection.getOutputStream();
                os.write(json.toString().getBytes());
                os.flush();
                os.close();

                int responseCode = connection.getResponseCode();
                Log.d(TAG, "Response: " + responseCode);

                if (responseCode == HttpURLConnection.HTTP_OK) {
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(connection.getInputStream())
                    );
                    StringBuilder response = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        response.append(line);
                    }
                    reader.close();

                    Log.d(TAG, "✅ Token created: " + response.toString());
                    callback.onSuccess();

                } else {
                    String errorMessage = "HTTP Error: " + responseCode;
                    try {
                        BufferedReader reader = new BufferedReader(
                                new InputStreamReader(connection.getErrorStream())
                        );
                        StringBuilder errorResponse = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) {
                            errorResponse.append(line);
                        }
                        reader.close();
                        if (errorResponse.length() > 0) {
                            errorMessage = errorResponse.toString();
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to read error", e);
                    }

                    Log.e(TAG, "Server error: " + errorMessage);
                    callback.onError(errorMessage);
                }

            } catch (Exception e) {
                Log.e(TAG, "Error sending token", e);
                callback.onError("Connection failed: " + e.getMessage());
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }).start();
    }

    private void addItem(String priceText) {
        try {
            double price = Double.parseDouble(priceText);
            selectedItems.add("₹" + price);
            totalAmount += price;
            updateDisplay();
        } catch (NumberFormatException e) {
            showToast("Invalid price");
        }
    }

    private void updateDisplay() {
        runOnUiThread(() -> {
            StringBuilder itemsText = new StringBuilder("Items:\n");
            for (String item : selectedItems) {
                itemsText.append(item).append("\n");
            }
            tvItems.setText(itemsText.toString());
            tvTotal.setText(String.format(Locale.getDefault(), "Total: ₹%.0f", totalAmount));
        });
    }

    private void clearBill() {
        selectedItems.clear();
        totalAmount = 0;
        tvItems.setText("Items:\n");
        tvTotal.setText("Total: ₹0");
        tvStatus.setText("Ready for next order");
    }

    private void saveBillToDatabase() {
        StringBuilder itemsList = new StringBuilder();
        for (String item : selectedItems) {
            itemsList.append(item).append(", ");
        }

        if (itemsList.length() > 0) {
            itemsList.setLength(itemsList.length() - 2);
        }

        long saleId = databaseHelper.addSale(itemsList.toString(), totalAmount);
        if (saleId != -1) {
            Log.d(TAG, "Bill saved to database: " + saleId);
        }
    }

    private void updateDashboard() {
        runOnUiThread(() -> {
            // Build pending tokens list
            StringBuilder pendingTokensStr = new StringBuilder();
            if (pendingTokenNumbers.isEmpty()) {
                pendingTokensStr.append("None");
            } else {
                int count = 0;
                for (String token : pendingTokenNumbers) {
                    if (count > 0) pendingTokensStr.append(", ");
                    pendingTokensStr.append("#").append(token);
                    count++;
                    // Limit display to 10 tokens to avoid overflow
                    if (count >= 10) {
                        int remaining = pendingTokenNumbers.size() - 10;
                        if (remaining > 0) {
                            pendingTokensStr.append(" +").append(remaining).append(" more");
                        }
                        break;
                    }
                }
            }

            String dashboard = "📊 DASHBOARD\n" +
                    "━━━━━━━━━━━━━━━━━━━━\n" +
                    "🎫 Tokens Created: " + tokensCreatedToday + "\n" +
                    "📄 Bills Printed: " + billsPrintedToday + "\n" +
                    "⏳ Pending Tokens: " + pendingTokenNumbers.size() + "\n" +
                    "   " + pendingTokensStr.toString() + "\n" +
                    "📋 Queued Customer Bills: " + pendingCustomerBills + "\n" +
                    "━━━━━━━━━━━━━━━━━━━━\n" +
                    "System: Active ✓";

            tvDashboard.setText(dashboard);
        });
    }

    private void showToast(String message) {
        runOnUiThread(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == 100) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }

            if (allGranted) {
                showToast("✅ All permissions granted");
                tvStatus.setText("Ready - All permissions granted");
            } else {
                showToast("⚠️ Some permissions denied");
                tvStatus.setText("⚠️ Some permissions denied");
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        // Unregister receiver
        LocalBroadcastManager.getInstance(this).unregisterReceiver(dashboardUpdateReceiver);

        if (databaseHelper != null) {
            databaseHelper.close();
        }

        Log.d(TAG, "MainActivity destroyed");
    }
}