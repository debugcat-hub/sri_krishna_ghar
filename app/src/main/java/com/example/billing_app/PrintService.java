package com.example.billing_app;

import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PrintService extends Service {

    private static final String TAG = "PrintService";
    private static final String CHANNEL_ID = "print_service_channel";
    private static final int NOTIFICATION_ID = 1002;

    // Printer configuration
    private static final String PRINTER_NAME = "Printer001";
    private static final UUID PRINTER_UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");

    // Action constants
    public static final String ACTION_START_SERVICE = "START_SERVICE";
    public static final String ACTION_QUEUE_PRINT_JOB = "QUEUE_PRINT_JOB";
    public static final String EXTRA_PRINT_DATA = "printData";

    // Priority levels
    private static final int PRIORITY_HIGH = 1; // Token bills (shopkeeper copy)
    private static final int PRIORITY_LOW = 2;  // Customer bills (after payment)

    // Bluetooth
    private BluetoothAdapter bluetoothAdapter;
    private BluetoothDevice printerDevice;
    private BluetoothSocket bluetoothSocket;
    private OutputStream outputStream;
    private boolean isPrinterConnected = false;

    // Print job queue with priority
    private final PriorityQueue<PrintJob> printQueue = new PriorityQueue<>(new Comparator<PrintJob>() {
        @Override
        public int compare(PrintJob job1, PrintJob job2) {
            // First compare by priority (lower number = higher priority)
            int priorityCompare = Integer.compare(job1.priority, job2.priority);
            if (priorityCompare != 0) {
                return priorityCompare;
            }
            // If same priority, compare by timestamp (FIFO)
            return Long.compare(job1.timestamp, job2.timestamp);
        }
    });

    // Thread management
    private ExecutorService executorService;
    private volatile boolean isProcessingQueue = false;
    private volatile boolean shouldContinueProcessing = true;
    private Handler mainHandler;

    // Wake lock
    private PowerManager.WakeLock wakeLock;

    // Print job class
    private static class PrintJob {
        String id;
        int priority;
        long timestamp;
        JSONObject data;

        PrintJob(String id, int priority, JSONObject data) {
            this.id = id;
            this.priority = priority;
            this.timestamp = System.currentTimeMillis();
            this.data = data;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "========================================");
        Log.d(TAG, "=== PRINT SERVICE CREATED ===");
        Log.d(TAG, "=== PRIORITY FIFO QUEUE SYSTEM ===");
        Log.d(TAG, "========================================");

        mainHandler = new Handler(Looper.getMainLooper());
        executorService = Executors.newFixedThreadPool(2);

        // Acquire wake lock
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager != null) {
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PrintService::WakeLock");
            wakeLock.acquire(60 * 60 * 1000L); // 1 hour
        }

        createNotificationChannel();
        startForeground(NOTIFICATION_ID, getNotification("Print service starting..."));

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();

        // Initialize printer connection
        executorService.execute(this::initializePrinterConnection);
    }

    private void initializePrinterConnection() {
        Log.d(TAG, "=== INITIALIZING PRINTER CONNECTION ===");
        updateNotification("Connecting to printer...");

        boolean connected = connectToPrinter();
        if (connected) {
            Log.d(TAG, "✅✅✅ PRINTER CONNECTED ✅✅✅");
            updateNotification("✅ Printer ready - Queue: 0");
            startQueueProcessor();
        } else {
            Log.e(TAG, "❌ PRINTER CONNECTION FAILED");
            updateNotification("❌ Printer failed - Retrying in 10s");
            mainHandler.postDelayed(this::initializePrinterConnection, 10000);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            Log.d(TAG, "onStartCommand - Action: " + action);

            if (ACTION_START_SERVICE.equals(action)) {
                Log.d(TAG, "Service started via START_SERVICE");
                updateNotification("📄 Print service running");
            } else if (ACTION_QUEUE_PRINT_JOB.equals(action)) {
                String printData = intent.getStringExtra(EXTRA_PRINT_DATA);
                if (printData != null) {
                    Log.d(TAG, "Print job received via ACTION_QUEUE_PRINT_JOB");
                    handlePrintJobQueue(printData);
                }
            } else if (intent.hasExtra(EXTRA_PRINT_DATA)) {
                String printData = intent.getStringExtra(EXTRA_PRINT_DATA);
                Log.d(TAG, "Print job received via EXTRA_PRINT_DATA");
                handlePrintJobQueue(printData);
            }
        }

        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Print Service",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Handles all printing with priority FIFO queue");

            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private android.app.Notification getNotification(String message) {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("SKG Print Service")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build();
    }

    private void updateNotification(String message) {
        Log.d(TAG, "📱 " + message);
        mainHandler.post(() -> {
            NotificationManagerCompat manager = NotificationManagerCompat.from(this);
            if (ActivityCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED) {
                manager.notify(NOTIFICATION_ID, getNotification(message));
            }
        });
    }

    private void updateQueueStatusNotification() {
        synchronized (printQueue) {
            int highPriorityJobs = 0;
            int lowPriorityJobs = 0;

            for (PrintJob job : printQueue) {
                if (job.priority == PRIORITY_HIGH) {
                    highPriorityJobs++;
                } else {
                    lowPriorityJobs++;
                }
            }

            String status = String.format("Queue: %d tokens | %d customers",
                    highPriorityJobs, lowPriorityJobs);
            updateNotification(status);
        }
    }

    private synchronized boolean connectToPrinter() {
        try {
            Log.d(TAG, "=== CONNECTING TO PRINTER ===");

            if (bluetoothAdapter == null) {
                Log.e(TAG, "❌ Bluetooth not available");
                return false;
            }

            if (!bluetoothAdapter.isEnabled()) {
                Log.e(TAG, "❌ Bluetooth not enabled");
                return false;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (ActivityCompat.checkSelfPermission(this, android.Manifest.permission.BLUETOOTH_CONNECT)
                        != PackageManager.PERMISSION_GRANTED) {
                    Log.e(TAG, "❌ Missing BLUETOOTH_CONNECT permission");
                    return false;
                }
            }

            closeBluetoothConnection();

            Set<BluetoothDevice> pairedDevices = bluetoothAdapter.getBondedDevices();
            Log.d(TAG, "Found " + pairedDevices.size() + " paired devices");

            for (BluetoothDevice device : pairedDevices) {
                String deviceName = device.getName();
                Log.d(TAG, "Device: " + deviceName);
                if (PRINTER_NAME.equals(deviceName)) {
                    printerDevice = device;
                    Log.d(TAG, "✅ Found " + PRINTER_NAME);
                    break;
                }
            }

            if (printerDevice == null) {
                Log.e(TAG, "❌ " + PRINTER_NAME + " not found");
                return false;
            }

            bluetoothSocket = printerDevice.createRfcommSocketToServiceRecord(PRINTER_UUID);

            Log.d(TAG, "Connecting...");
            bluetoothSocket.connect();

            outputStream = bluetoothSocket.getOutputStream();
            isPrinterConnected = true;

            Log.d(TAG, "✅✅✅ PRINTER CONNECTED ✅✅✅");

            // Test print
            try {
                String testPrint = "\n=== Print Service Active ===\n" +
                        "Time: " + new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date()) + "\n" +
                        "Queue: Priority FIFO\n" +
                        "High Priority (1): Tokens\n" +
                        "Low Priority (2): Customer Bills\n" +
                        "============================\n\n";
                outputStream.write(testPrint.getBytes());
                outputStream.flush();
                Log.d(TAG, "✅ Test print sent");
            } catch (IOException e) {
                Log.e(TAG, "⚠️ Test print failed: " + e.getMessage());
            }

            return true;

        } catch (IOException e) {
            Log.e(TAG, "❌ Connection failed: " + e.getMessage());
            isPrinterConnected = false;
            outputStream = null;
            return false;
        } catch (SecurityException e) {
            Log.e(TAG, "❌ Permission denied: " + e.getMessage());
            return false;
        }
    }

    private void closeBluetoothConnection() {
        try {
            if (outputStream != null) {
                outputStream.close();
                outputStream = null;
            }
            if (bluetoothSocket != null && bluetoothSocket.isConnected()) {
                bluetoothSocket.close();
                bluetoothSocket = null;
            }
            isPrinterConnected = false;
            Log.d(TAG, "Bluetooth connection closed");
        } catch (IOException e) {
            Log.e(TAG, "Error closing Bluetooth: " + e.getMessage());
        }
    }

    private void handlePrintJobQueue(String printData) {
        executorService.execute(() -> {
            try {
                if (printData == null || printData.isEmpty()) {
                    Log.e(TAG, "❌ No print data");
                    return;
                }

                Log.d(TAG, "📥 Processing print job request");
                Log.d(TAG, "Data: " + printData.substring(0, Math.min(200, printData.length())));

                JSONObject printJson = new JSONObject(printData);
                String type = printJson.optString("type", "UNKNOWN");
                int priority = printJson.optInt("priority", PRIORITY_LOW);
                String tokenNumber = printJson.optString("tokenNumber", "N/A");

                String jobId = type + "_" + tokenNumber + "_" + System.currentTimeMillis();

                // Create and queue the print job
                PrintJob job = new PrintJob(jobId, priority, printJson);
                synchronized (printQueue) {
                    printQueue.offer(job);
                }

                Log.d(TAG, "✅ Queued: " + jobId);
                Log.d(TAG, "   Type: " + type);
                Log.d(TAG, "   Priority: " + priority + " (" + (priority == 1 ? "HIGH" : "LOW") + ")");
                Log.d(TAG, "   Token: #" + tokenNumber);
                Log.d(TAG, "   Queue size: " + printQueue.size());

                logQueueContents();
                updateQueueStatusNotification();

                if (!isProcessingQueue) {
                    Log.d(TAG, "🚀 Starting queue processor");
                    startQueueProcessor();
                }

            } catch (Exception e) {
                Log.e(TAG, "❌ Error queuing job: " + e.getMessage());
                e.printStackTrace();
            }
        });
    }

    private void logQueueContents() {
        synchronized (printQueue) {
            Log.d(TAG, "📋 Queue contents (" + printQueue.size() + " jobs):");
            int i = 1;
            for (PrintJob job : printQueue) {
                String priorityName = job.priority == PRIORITY_HIGH ? "HIGH" : "LOW";
                Log.d(TAG, "  " + i + ". " + job.data.optString("type") +
                        " | Priority: " + job.priority + " (" + priorityName + ")" +
                        " | Token: #" + job.data.optString("tokenNumber"));
                i++;
            }
        }
    }

    private void startQueueProcessor() {
        if (isProcessingQueue) {
            Log.d(TAG, "⚠️ Queue processor already running");
            return;
        }

        executorService.execute(() -> {
            isProcessingQueue = true;
            Log.d(TAG, "🚀🚀🚀 QUEUE PROCESSOR STARTED 🚀🚀🚀");

            while (shouldContinueProcessing) {
                try {
                    PrintJob job = null;

                    synchronized (printQueue) {
                        job = printQueue.poll();
                    }

                    if (job == null) {
                        Log.d(TAG, "🔭 Queue empty, waiting...");
                        Thread.sleep(2000);
                        continue;
                    }

                    String type = job.data.optString("type");
                    String tokenNumber = job.data.optString("tokenNumber");
                    String priorityName = job.priority == PRIORITY_HIGH ? "HIGH" : "LOW";

                    Log.d(TAG, "");
                    Log.d(TAG, "🎯🎯🎯 PROCESSING JOB 🎯🎯🎯");
                    Log.d(TAG, "ID: " + job.id);
                    Log.d(TAG, "Type: " + type);
                    Log.d(TAG, "Priority: " + job.priority + " (" + priorityName + ")");
                    Log.d(TAG, "Token: #" + tokenNumber);

                    updateNotification("🖨️ Printing " + type + " #" + tokenNumber);

                    boolean success = processPrintJob(job);

                    if (success) {
                        Log.d(TAG, "✅✅✅ JOB COMPLETED ✅✅✅");

                        // Send dashboard update
                        String eventType = type.equals("TOKEN_BILL") ? "TOKEN_PRINTED" : "CUSTOMER_BILL_PRINTED";
                        sendDashboardUpdate(eventType, tokenNumber);

                        showPrintSuccessNotification(type, "Token #" + tokenNumber);
                    } else {
                        Log.e(TAG, "❌❌❌ JOB FAILED ❌❌❌");
                        synchronized (printQueue) {
                            printQueue.offer(job);
                            Log.d(TAG, "🔄 Re-queued failed job");
                        }
                    }

                    updateQueueStatusNotification();
                    Thread.sleep(1000);

                } catch (InterruptedException e) {
                    Log.d(TAG, "Queue processor interrupted");
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    Log.e(TAG, "❌ Queue processor error: " + e.getMessage());
                    e.printStackTrace();
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }

            isProcessingQueue = false;
            Log.d(TAG, "🛑 Queue processor stopped");
        });
    }

    private boolean processPrintJob(PrintJob job) {
        try {
            String type = job.data.optString("type", "UNKNOWN");
            Log.d(TAG, "=== PROCESSING: " + job.id + " ===");

            if (!isPrinterConnected || outputStream == null) {
                Log.w(TAG, "⚠️ Printer not connected, reconnecting...");
                boolean reconnected = connectToPrinter();
                if (!reconnected) {
                    Log.e(TAG, "❌ Reconnection failed");
                    return false;
                }
            }

            String billText;
            if ("TOKEN_BILL".equals(type)) {
                billText = generateTokenBill(job.data);
            } else if ("CUSTOMER_BILL".equals(type)) {
                billText = generateCustomerBill(job.data);
            } else {
                Log.e(TAG, "❌ Unknown type: " + type);
                return false;
            }

            Log.d(TAG, "Generated bill (" + billText.length() + " chars)");
            printText(billText);

            Log.d(TAG, "✅✅✅ PRINTED SUCCESSFULLY ✅✅✅");
            return true;

        } catch (Exception e) {
            Log.e(TAG, "❌❌❌ PRINT ERROR: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }

    private void printText(String text) throws IOException {
        if (!isPrinterConnected || outputStream == null) {
            throw new IOException("Printer not connected");
        }

        Log.d(TAG, "📄 Printing " + text.length() + " bytes");
        outputStream.write(text.getBytes());
        outputStream.flush();
        Log.d(TAG, "✅ Print data sent");

        // Auto-cut paper after printing
        autoCutPaper();
    }

    /**
     * Sends paper cut command to the thermal printer
     * Uses ESC/POS standard commands for paper cutting
     */
    private void autoCutPaper() {
        try {
            if (!isPrinterConnected || outputStream == null) {
                Log.w(TAG, "⚠️ Cannot cut - printer not connected");
                return;
            }

            // ESC/POS paper cut commands
            // Full cut: ESC i (1B 69)
            // Partial cut: ESC m (1B 6D)

            // Using partial cut (more common and safer)
            byte[] partialCut = new byte[]{0x1B, 0x6D};

            // Alternative: Full cut command
            // byte[] fullCut = new byte[]{0x1B, 0x69};

            // Some printers use: GS V (1D 56)
            // GS V 0 - Full cut
            // GS V 1 - Partial cut
            byte[] gsCut = new byte[]{0x1D, 0x56, 0x01}; // Partial cut

            // Try standard ESC/POS cut command first
            outputStream.write(partialCut);
            outputStream.flush();

            // Small delay for printer to process
            Thread.sleep(100);

            // Try alternative GS cut command (some printers prefer this)
            outputStream.write(gsCut);
            outputStream.flush();

            Log.d(TAG, "✂️ Paper cut command sent");

        } catch (IOException e) {
            Log.e(TAG, "❌ Error sending cut command: " + e.getMessage());
        } catch (InterruptedException e) {
            Log.e(TAG, "❌ Cut delay interrupted: " + e.getMessage());
            Thread.currentThread().interrupt();
        }
    }

    private String generateTokenBill(JSONObject data) throws Exception {
        String tokenNumber = data.optString("tokenNumber", "N/A");
        double amount = data.optDouble("amount", 0);
        String time = data.optString("time", "");
        String date = data.optString("date", "");

        if (time.isEmpty()) {
            time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
        }
        if (date.isEmpty()) {
            date = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(new Date());
        }

        JSONArray itemsArray = data.optJSONArray("items");
        StringBuilder itemsList = new StringBuilder();
        if (itemsArray != null && itemsArray.length() > 0) {
            for (int i = 0; i < itemsArray.length(); i++) {
                itemsList.append("  ").append(i + 1).append(". ")
                        .append(itemsArray.getString(i)).append("\n");
            }
        }

        StringBuilder bill = new StringBuilder();
        bill.append("\n\n");
        bill.append("================================\n");
        bill.append("      SRI KRISHNA GHAR\n");
        bill.append("      TOKEN (PRIORITY 1)\n");
        bill.append("================================\n");
        bill.append("Token: #").append(tokenNumber).append("\n");
        bill.append("Date: ").append(date).append("\n");
        bill.append("Time: ").append(time).append("\n");
        bill.append("--------------------------------\n");

        if (itemsList.length() > 0) {
            bill.append("Items:\n");
            bill.append(itemsList);
            bill.append("--------------------------------\n");
        }

        bill.append("Total: ₹").append(String.format(Locale.getDefault(), "%.0f", amount)).append("\n");
        bill.append("Status: PENDING PAYMENT\n");
        bill.append("================================\n");
        bill.append("   Customer: Pay online\n");
        bill.append("   Select Token #").append(tokenNumber).append("\n");
        bill.append("   Then collect food\n");
        bill.append("================================\n");
        bill.append("\n\n\n\n");

        return bill.toString();
    }

    private String generateCustomerBill(JSONObject data) throws Exception {
        String tokenNumber = data.optString("tokenNumber", "N/A");
        double amount = data.optDouble("amount", 0);
        String method = data.optString("method", "ONLINE");
        String customerName = data.optString("customerName", "Guest");
        String time = data.optString("time", "");
        String date = data.optString("date", "");

        if (time.isEmpty()) {
            time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
        }
        if (date.isEmpty()) {
            date = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(new Date());
        }

        JSONArray itemsArray = data.optJSONArray("items");
        StringBuilder itemsList = new StringBuilder();
        if (itemsArray != null && itemsArray.length() > 0) {
            for (int i = 0; i < itemsArray.length(); i++) {
                itemsList.append("  ").append(i + 1).append(". ")
                        .append(itemsArray.getString(i)).append("\n");
            }
        }

        StringBuilder bill = new StringBuilder();
        bill.append("\n\n");
        bill.append("================================\n");
        bill.append("      SRI KRISHNA GHAR\n");
        bill.append("   CUSTOMER COPY (PRIORITY 2)\n");
        bill.append("================================\n");
        bill.append("Token: #").append(tokenNumber).append("\n");
        bill.append("Customer: ").append(customerName).append("\n");
        bill.append("Date: ").append(date).append("\n");
        bill.append("Time: ").append(time).append("\n");
        bill.append("--------------------------------\n");

        if (itemsList.length() > 0) {
            bill.append("Items:\n");
            bill.append(itemsList);
            bill.append("--------------------------------\n");
        }

        bill.append("Total: ₹").append(String.format(Locale.getDefault(), "%.0f", amount)).append("\n");
        bill.append("Payment: ").append(method).append("\n");
        bill.append("Status: PAID ✓\n");
        bill.append("================================\n");
        bill.append("    Payment Confirmed\n");
        bill.append("       Thank You!\n");
        bill.append("      Visit Again\n");
        bill.append("================================\n");
        bill.append("\n\n\n\n");

        return bill.toString();
    }

    private void sendDashboardUpdate(String eventType, String tokenNumber) {
        Intent intent = new Intent("UPDATE_DASHBOARD");
        intent.putExtra("eventType", eventType);
        intent.putExtra("tokenNumber", tokenNumber);
        LocalBroadcastManager.getInstance(this).sendBroadcast(intent);
        Log.d(TAG, "📊 Dashboard update: " + eventType + " - Token: " + tokenNumber);
    }

    private void showPrintSuccessNotification(String type, String details) {
        mainHandler.post(() -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        "print_success",
                        "Print Success",
                        NotificationManager.IMPORTANCE_HIGH
                );
                NotificationManager manager = getSystemService(NotificationManager.class);
                if (manager != null) {
                    manager.createNotificationChannel(channel);
                }
            }

            NotificationCompat.Builder builder = new NotificationCompat.Builder(this, "print_success")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("✅ " + type + " Printed")
                    .setContentText(details)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true);

            NotificationManagerCompat manager = NotificationManagerCompat.from(this);
            if (ActivityCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED) {
                manager.notify((int) System.currentTimeMillis(), builder.build());
            }
        });
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "=== PRINT SERVICE DESTROYED ===");

        shouldContinueProcessing = false;

        if (executorService != null) {
            executorService.shutdownNow();
        }

        closeBluetoothConnection();

        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }

        Log.d(TAG, "Cleanup complete");
    }
}